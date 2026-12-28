package dyntabs.ai.fill;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.time.LocalDate;

import org.junit.jupiter.api.Test;

/**
 * Unit tests for {@link FillEngine}. No model, no CDI, no network: every assertion here is about
 * reflection, string matching and arithmetic, so each one runs in microseconds and fails for
 * exactly one reason.
 *
 * <h2>Why these particular cases</h2>
 *
 * <p>Each test below pins a measurement that was first made by hand, against a real document, while
 * the engine was being built. The second form the engine was pointed at - a product dialog written
 * long before it existed - exposed four defects in one afternoon, and all four were in code that was
 * about to be promoted into this library. They are tests now so that they stay fixed.</p>
 *
 * <p>The engine reaches CDI in exactly one place, {@link FillEngine#resolverFor(Class)}, which is
 * {@code protected} for this reason: a test overrides it and hands back a plain object, so no
 * container is needed.</p>
 */
class FillEngineTest {

    /**
     * A document in Serbian with European dates and amounts. The engine was originally written
     * against US formats and quietly failed on this one, which is why it is the fixture here.
     */
    private static final String DOCUMENT = """
            Faktura br. 1/26
            Naziv firme: Đorđević Trgovina d.o.o.
            Datum: 25.12.2026.
            Rok za uplatu: 24.01.2027.
            Sifra artikla: 21500
            Masa posiljke: 1500.75 g
            Na stanju: 5 kom
            Jedinicna cena: 12.400,00 RSD
            Ukupno: 1.234.567,89 RSD
            Molimo uplatu u celosti do navedenog roka.
            Obveznik nije u sistemu PDV-a.
            Hvala na saradnji.
            """;

    // =================================================================================
    // A primitive cannot say that the document was silent.
    // =================================================================================

    static class PrimitiveDraft {
        @FillField(component = "quantity") private int quantity;
        @FillField(component = "active") private boolean active;
        @FillField(component = "name") private String name;
    }

    /**
     * The measurement this pins: a product document with no stock figure produced
     * {@code FILLED quantity = 0 from: Datum: 20.12.2026.} - an invented value, wearing the marker
     * that claims a machine read it, citing the invoice date as its source. The field was
     * {@code int}, so "absent" and "zero" were the same bit pattern.
     */
    @Test
    void refusesAPrimitiveTargetBeforeReadingAnything() {
        assertThatThrownBy(() -> engine().fill(new PrimitiveDraft(), DOCUMENT))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("quantity is int, use Integer")
                .hasMessageContaining("active is boolean, use Boolean")
                .hasMessageContaining("PrimitiveDraft");
    }

    static class BoxedDraft {
        @FillField(component = "quantity") private Integer quantity;
        @FillField(component = "name") private String name;
    }

    @Test
    void acceptsTheBoxedEquivalent() {
        BoxedDraft draft = new BoxedDraft();
        draft.quantity = 5;
        draft.name = "Đorđević Trgovina d.o.o.";

        FillResult result = engine().fill(draft, DOCUMENT);

        assertThat(result.filled()).hasSize(2);
        assertThat(result.skipped()).isEmpty();
    }

    @Test
    void leavesAFieldTheDocumentNeverMentionedEmpty() {
        BoxedDraft draft = new BoxedDraft();
        draft.name = "Đorđević Trgovina d.o.o.";
        // quantity stays null: the model found nothing to put there

        FillResult result = engine().fill(draft, DOCUMENT);

        assertThat(result.filled()).extracting(FilledField::componentId).containsExactly("name");
        assertThat(result.skipped()).extracting(SkippedField::componentId).containsExactly("quantity");
        assertThat(result.skipped().get(0).reason()).isEqualTo("the document does not mention it");
        assertThat(result.total()).isEqualTo(2);
    }

    // =================================================================================
    // A number must stand on its own, not sit inside a longer one.
    // =================================================================================

    @Test
    void doesNotFindAShortNumberInsideALongerOne() {
        // 1500 occurs twice in the document - inside "21500" and inside "1500.75" - and in neither
        // place does it mean 1500.
        assertThat(FillEngine.locate(DOCUMENT, 1500)).contains("could not be located");
    }

    @Test
    void findsANumberThatReallyStandsAlone() {
        assertThat(FillEngine.locate(DOCUMENT, 5)).isEqualTo("Na stanju: 5 kom");
    }

    @Test
    void doesNotAttachAZeroToADate() {
        assertThat(FillEngine.locate(DOCUMENT, 0)).contains("could not be located");
    }

    // =================================================================================
    // European number and date formats.
    // =================================================================================

    @Test
    void findsADoubleWrittenInTheGermanStyle() {
        // The engine holds 12400.0; the document says 12.400,00.
        assertThat(FillEngine.locate(DOCUMENT, 12400.0)).isEqualTo("Jedinicna cena: 12.400,00 RSD");
    }

    @Test
    void findsABigDecimalWithoutLosingDigitsOnTheWay() {
        // Formatting this through a double would be lossy, which is why BigDecimal is formatted
        // as itself.
        assertThat(FillEngine.locate(DOCUMENT, new BigDecimal("1234567.89")))
                .isEqualTo("Ukupno: 1.234.567,89 RSD");
    }

    @Test
    void findsAnIntegerWrittenWithoutDecimals() {
        // %f refuses an Integer outright, so whole numbers are widened before formatting. When
        // that was missing the engine threw IllegalFormatConversionException on every int field.
        assertThat(FillEngine.locate("Sifra: 21500\n", 21500)).isEqualTo("Sifra: 21500");
    }

    @Test
    void findsADateWrittenTheEuropeanWayWithATrailingDot() {
        assertThat(FillEngine.locate(DOCUMENT, LocalDate.of(2026, 12, 25)))
                .isEqualTo("Datum: 25.12.2026.");
    }

    @Test
    void findsADateWrittenTheIsoWay() {
        assertThat(FillEngine.locate("Issue date: 2026-12-25\n", LocalDate.of(2026, 12, 25)))
                .isEqualTo("Issue date: 2026-12-25");
    }

    // =================================================================================
    // Provenance: the shortest line, or an honest admission.
    // =================================================================================

    @Test
    void prefersTheShortestLineThatHoldsTheValue() {
        String text = "Total\nThe grand total for this order including delivery is 500,00 RSD\n"
                    + "Ukupno: 500,00 RSD\n";
        assertThat(FillEngine.locate(text, new BigDecimal("500.00"))).isEqualTo("Ukupno: 500,00 RSD");
    }

    @Test
    void saysWhenAValueWasAssembledFromSeveralLines() {
        String note = "Molimo uplatu u celosti do navedenog roka. Obveznik nije u sistemu PDV-a. "
                    + "Hvala na saradnji.";
        String located = FillEngine.locate(DOCUMENT, note);

        assertThat(located).startsWith("assembled from 3 lines of the document:");
        assertThat(located).contains("Obveznik nije u sistemu PDV-a.");
    }

    @Test
    void admitsWhenItCannotLocateTheWordingAtAll() {
        assertThat(FillEngine.locate(DOCUMENT, "nothing like this appears anywhere"))
                .isEqualTo("value taken from the document; the exact wording could not be located");
    }

    @Test
    void survivesAnEmptyDocument() {
        assertThat(FillEngine.locate("", "anything"))
                .isEqualTo("value taken from the document; the exact wording could not be located");
        assertThat(FillEngine.locate(null, "anything"))
                .isEqualTo("value taken from the document; the exact wording could not be located");
    }

    // =================================================================================
    // oneOf: a value the form cannot accept is refused.
    // =================================================================================

    static class OneOfDraft {
        @FillField(component = "currency", oneOf = {"RSD", "EUR", "USD"}) private String currency;
    }

    @Test
    void acceptsAValueTheFormCanHold() {
        OneOfDraft draft = new OneOfDraft();
        draft.currency = "RSD";

        assertThat(engine().fill(draft, DOCUMENT).filled())
                .extracting(FilledField::value).containsExactly("RSD");
    }

    @Test
    void refusesAValueTheFormCannotHoldAndSaysWhichOnesItCan() {
        OneOfDraft draft = new OneOfDraft();
        draft.currency = "dinar";

        FillResult result = engine().fill(draft, DOCUMENT);

        assertThat(result.filled()).isEmpty();
        assertThat(result.skipped().get(0).reason())
                .contains("dinar").contains("RSD").contains("EUR").contains("USD");
    }

    // =================================================================================
    // A resolver turns what the document says into what the form stores.
    // =================================================================================

    static class ResolvedDraft {
        @FillField(component = "customer", resolver = NameToId.class) private String customer;
    }

    /** Stands in for a real catalogue lookup: one known company, everything else unknown. */
    static class NameToId implements FillResolver<Long> {
        @Override
        public Resolution<Long> resolve(String fromDocument) {
            if (fromDocument.contains("Đorđević")) {
                return Resolution.of(4712L, "Đorđević Trgovina d.o.o.");
            }
            return Resolution.notFound("no customer called " + fromDocument);
        }
    }

    @Test
    void storesWhatTheResolverReturnedNotWhatTheDocumentSaid() {
        ResolvedDraft draft = new ResolvedDraft();
        draft.customer = "Đorđević Trgovina d.o.o.";

        FilledField filled = engine().fill(draft, DOCUMENT).filled().get(0);

        assertThat(filled.value()).isEqualTo(4712L);
        assertThat(filled.sourceText()).isEqualTo("Naziv firme: Đorđević Trgovina d.o.o.");
    }

    @Test
    void skipsWithTheResolversOwnReasonWhenItFindsNothing() {
        ResolvedDraft draft = new ResolvedDraft();
        draft.customer = "Some Company That Does Not Exist";

        FillResult result = engine().fill(draft, DOCUMENT);

        assertThat(result.filled()).isEmpty();
        assertThat(result.skipped().get(0).reason())
                .isEqualTo("no customer called Some Company That Does Not Exist");
    }

    // =================================================================================
    // The summary the user reads.
    // =================================================================================

    @Test
    void summarisesWhatHappenedInWordsAUserCanRead() {
        BoxedDraft draft = new BoxedDraft();
        draft.name = "Đorđević Trgovina d.o.o.";

        String summary = engine().fill(draft, DOCUMENT).summary("faktura.docx");

        assertThat(summary).contains("1 of 2").contains("faktura.docx")
                .contains("quantity was left empty");
    }

    // =================================================================================

    /**
     * An engine whose only contact with CDI has been replaced by a plain {@code new}.
     *
     * @return an engine ready to use without a container
     */
    private static FillEngine engine() {
        return new FillEngine() {
            @Override
            protected FillResolver<Object> resolverFor(Class<?> resolverClass) {
                try {
                    @SuppressWarnings("unchecked")
                    FillResolver<Object> resolver =
                            (FillResolver<Object>) resolverClass.getDeclaredConstructor().newInstance();
                    return resolver;
                } catch (ReflectiveOperationException e) {
                    throw new IllegalStateException("test resolver " + resolverClass, e);
                }
            }
        };
    }
}
