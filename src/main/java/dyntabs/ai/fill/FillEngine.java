package dyntabs.ai.fill;

import java.lang.reflect.Field;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.inject.Any;
import jakarta.enterprise.inject.Instance;
import jakarta.inject.Inject;

/**
 * Turns an extracted document object into the list of form fields to fill, and the list to leave
 * alone with a reason.
 *
 * <h2>Where this sits</h2>
 * <pre>
 *   PDF --Tika--&gt; text --extract()--&gt; InvoiceDraft --THIS CLASS--&gt; FillResult --SSE--&gt; the form
 * </pre>
 *
 * <p>Everything upstream is the model's work; everything downstream is the browser's. This class is
 * the only place that decides <b>whether a value is allowed to reach a form field at all</b>, which
 * is why all three of the project's filling rules live here and nowhere else.</p>
 *
 * <h2>The three rules, as the code applies them</h2>
 * <ol>
 *   <li><b>A property the document did not mention is skipped.</b> {@code null} or blank means the
 *       document was silent, and silence is reported, never filled in. Nothing is inferred because a
 *       form happens to have a slot for it.</li>
 *   <li><b>A value outside a declared list is refused.</b> {@code @FillField(oneOf = {"USD", "EUR",
 *       "RSD"})} and the model produced "dollars"? The field stays empty and says so. A fixed list is
 *       a promise the form makes to its own converter.</li>
 *   <li><b>A name is resolved by our code, and only an unambiguous answer fills the field.</b>
 *       {@link Resolution.Outcome#NOT_FOUND} and {@link Resolution.Outcome#AMBIGUOUS} both leave the field
 *       empty with the resolver's own sentence attached.</li>
 * </ol>
 *
 * <h2>Where {@code sourceText} comes from, and when it honestly cannot</h2>
 * <p>Extraction returns values, not provenance — the model is not asked where it read each one,
 * because an answer to that question is as inventable as any other. Instead this class <b>looks the
 * value up in the document text itself</b> and reports the line it found it on.</p>
 *
 * <p>That works whenever the value survives into the text unchanged: {@code 0000001},
 * {@code 2026-12-25}, {@code USD}. It fails for a value the extraction reformatted — the document
 * says {@code $1,500.00} and the object holds {@code 1500.0}. A few renderings are tried
 * ({@code 1500.0}, {@code 1500.00}, {@code 1,500.00}), and when none is found the tooltip says so
 * plainly:</p>
 *
 * <pre>   value taken from the document; the exact wording could not be located</pre>
 *
 * <p><b>It never invents a snippet.</b> A tooltip whose only job is to be checkable becomes worse
 * than nothing the first time it shows a line the document does not contain.</p>
 *
 * <h2>Familiar analogy</h2>
 * <p>A proof-reader marking up a translation: each sentence gets a margin note pointing at the line
 * of the original. Where the translator rephrased so heavily that no line matches, the note says
 * "rephrased" rather than pointing at a line that only looks close.</p>
 *
 * @author svetozar.radojcin
 * @see FillField
 * @see FillResult
 */
@ApplicationScoped
public class FillEngine {

    /** Creates the engine; CDI builds one per application. */
    public FillEngine() {
    }

    /** Used to obtain the resolver bean a {@link FillField#resolver()} names. */
    @Inject
    @Any
    private Instance<Object> beans;

    /**
     * Decides, property by property, what the form may be given.
     *
     * @param draft        the object {@code EasyAI.extract(...)} produced, carrying
     *                     {@link FillField} annotations
     * @param documentText the document's plain text, the same text extraction was run on; used only
     *                     to locate the wording behind each value
     * @return what to fill and what was deliberately left alone
     */
    public FillResult fill(Object draft, String documentText) {
        List<FilledField> filled = new ArrayList<>();
        List<SkippedField> skipped = new ArrayList<>();

        refusePrimitives(draft.getClass());

        for (Field property : draft.getClass().getDeclaredFields()) {
            FillField mapping = property.getAnnotation(FillField.class);
            if (mapping == null) {
                continue;
            }
            consider(draft, property, mapping, documentText, filled, skipped);
        }
        return new FillResult(filled, skipped);
    }

    /**
     * Refuses a draft whose annotated fields are primitives, before a single value is read.
     *
     * <h2>The measurement that put this here</h2>
     *
     * <p>A supplier offer that says nothing at all about stock was run through a draft declaring
     * {@code int quantity}, because {@code model.Product} declares it that way and a developer
     * would naturally match it. The result:</p>
     *
     * <pre>FILLED  quantity = 0   from: Datum: 20.12.2026.</pre>
     *
     * <p>Read that again. The document has no quantity. The form was given {@code 0}. It wears the
     * amber bar that says a machine read it from the document, and the tooltip cites the invoice
     * date as its source, because {@code 0} does occur inside {@code 20.12.2026}. An invented
     * number, presented as sourced, with a citation that looks sound. That is worse than failing.</p>
     *
     * <p>The cause is not a bug to patch: a primitive <b>cannot represent "the document did not
     * say"</b>. {@code 0} and {@code false} are indistinguishable from values the document stated.
     * So the engine refuses the draft instead of guessing, in the same spirit as the library's
     * fail-closed tool gate: a loud failure at development time beats a quiet lie in production.</p>
     *
     * <h2>Familiar analogy</h2>
     *
     * <p>A paper form with no blank option, where "none" and "zero" share a box. The fix is not to
     * read the handwriting more carefully; it is to print a form that has a blank.</p>
     *
     * @param draftType the class being filled
     * @throws IllegalStateException naming every offending field and the boxed type to use instead
     */
    static void refusePrimitives(Class<?> draftType) {
        List<String> offenders = new ArrayList<>();
        for (Field property : draftType.getDeclaredFields()) {
            if (property.getAnnotation(FillField.class) != null && property.getType().isPrimitive()) {
                offenders.add(property.getName() + " is " + property.getType().getName()
                        + ", use " + boxed(property.getType()));
            }
        }
        if (!offenders.isEmpty()) {
            throw new IllegalStateException(
                    "@FillField cannot target a primitive, because a primitive cannot say that the "
                    + "document was silent - 0 and false look exactly like values that were read. In "
                    + draftType.getSimpleName() + ": " + String.join("; ", offenders) + ".");
        }
    }

    /**
     * The wrapper type to recommend in place of a primitive.
     *
     * @param primitive the primitive type
     * @return the name of the boxed type, e.g. {@code Integer} for {@code int}
     */
    private static String boxed(Class<?> primitive) {
        if (primitive == int.class) { return "Integer"; }
        if (primitive == long.class) { return "Long"; }
        if (primitive == double.class) { return "Double"; }
        if (primitive == float.class) { return "Float"; }
        if (primitive == boolean.class) { return "Boolean"; }
        if (primitive == short.class) { return "Short"; }
        if (primitive == byte.class) { return "Byte"; }
        if (primitive == char.class) { return "Character"; }
        return "its boxed type";
    }

    /** Applies the three rules to one property. */
    private void consider(Object draft, Field property, FillField mapping, String documentText,
                          List<FilledField> filled, List<SkippedField> skipped) {

        Object value = read(draft, property);
        String component = mapping.component();

        // Rule 1 - the document said nothing.
        if (value == null || String.valueOf(value).isBlank()) {
            skipped.add(new SkippedField(component, "the document does not mention it"));
            return;
        }

        // Rule 2 - a value outside a declared list is not a value.
        String[] allowed = mapping.oneOf();
        if (allowed.length > 0 && Arrays.stream(allowed).noneMatch(value::equals)) {
            skipped.add(new SkippedField(component,
                    "\"" + value + "\" is not one of " + String.join(", ", allowed)));
            return;
        }

        // Rule 3 - a name becomes a key only when exactly one thing matches.
        if (mapping.resolver() != Void.class) {
            Resolution<?> resolution = resolverFor(mapping.resolver()).resolve(String.valueOf(value));
            if (!resolution.isResolved()) {
                skipped.add(new SkippedField(component,
                        resolution.reason().orElse("could not be resolved")));
                return;
            }
            filled.add(new FilledField(component, resolution.value().orElseThrow(),
                    locate(documentText, value)));
            return;
        }

        filled.add(new FilledField(component, value, locate(documentText, value)));
    }

    /** Reads a private property without requiring a getter naming convention. */
    private static Object read(Object draft, Field property) {
        try {
            property.setAccessible(true);
            return property.get(draft);
        } catch (IllegalAccessException e) {
            throw new IllegalStateException(
                    "cannot read " + property.getName() + " of " + draft.getClass().getName(), e);
        }
    }

    /**
     * Obtains the resolver bean the annotation names.
     *
     * <p>Deliberately {@code protected} rather than {@code private}: it is the one line of this class
     * that needs a running container, so overriding it is how the engine's rules can be exercised
     * without deploying. That is a testing seam and is not pretended to be anything else.</p>
     *
     * @param resolverClass the class named by {@link FillField#resolver()}
     * @return the resolver bean
     * @throws IllegalStateException when no such bean exists
     */
    @SuppressWarnings("unchecked")
    protected FillResolver<Object> resolverFor(Class<?> resolverClass) {
        Instance<?> candidate = beans.select(resolverClass);
        if (candidate.isUnsatisfied()) {
            throw new IllegalStateException("no CDI bean of type " + resolverClass.getName()
                    + "; a @FillField resolver must be a bean");
        }
        return (FillResolver<Object>) candidate.get();
    }

    /**
     * Finds the line of the document a value was read from.
     *
     * @param documentText the document's plain text
     * @param value        the extracted value
     * @return the containing line, trimmed, or an honest admission that it was not found
     */
    public static String locate(String documentText, Object value) {
        if (documentText == null || documentText.isBlank()) {
            return UNLOCATED;
        }
        String line = bestLine(documentText, renderings(value));
        if (line != null) {
            return line;
        }

        // The value may have been assembled out of several lines, which is normal for a field that
        // gathers a table's rows or a paragraph's sentences. Then no single line holds it, and the
        // honest answer is not "I could not find it" but "here are the lines it was built from".
        List<String> parts = new ArrayList<>();
        for (String piece : String.valueOf(value).split(";|(?<=\\.)\\s+")) {
            String trimmed = piece.trim();
            if (trimmed.length() >= 8) {
                String found = bestLine(documentText, List.of(trimmed));
                if (found != null && !parts.contains(found)) {
                    parts.add(found);
                }
            }
        }
        if (parts.size() >= 2) {
            return "assembled from " + parts.size() + " lines of the document:\n"
                    + String.join("\n", parts);
        }
        return UNLOCATED;
    }

    /** Shown when a value cannot be traced back to the document's own words. */
    private static final String UNLOCATED =
            "value taken from the document; the exact wording could not be located";

    /**
     * The line of the document that best shows where a value came from.
     *
     * <h2>Why the first matching line is the wrong answer</h2>
     *
     * <p>Measured on the Serbian invoice: the field {@code currency} holds {@code RSD}, and the
     * first line containing {@code RSD} is a table row —</p>
     *
     * <pre>Dizajn web sajta  1 kom  1.500,00 RSD  1.500,00 RSD</pre>
     *
     * <p>which is true but useless; the user hovers a currency dropdown and is shown a line item.
     * Among all the lines that contain the value, the <b>shortest</b> is the one where it carries
     * the most weight — here {@code Ukupno: 3.500,00 RSD}. A three-letter value appears all over a
     * document; a line that is almost nothing but that value is where it is actually being said.</p>
     *
     * <h2>Familiar analogy</h2>
     *
     * <p>Asked where a quote comes from, you cite the sentence, not the chapter that contains it.</p>
     *
     * @param documentText the whole document
     * @param renderings   the spellings to look for, tried in order
     * @return the shortest line containing the first rendering that occurs at all, or {@code null}
     */
    private static String bestLine(String documentText, List<String> renderings) {
        for (String rendering : renderings) {
            if (rendering == null || rendering.isBlank()) {
                continue;
            }
            String shortest = null;
            for (String line : documentText.split("\\R")) {
                if (holdsValue(line, rendering)
                        && (shortest == null || line.trim().length() < shortest.length())) {
                    shortest = line.trim();
                }
            }
            if (shortest != null) {
                return shortest;
            }
        }
        return null;
    }

    /** The spellings a value may have had in the document before extraction normalised it. */

    /**
     * Whether a line really states a value, rather than merely containing its characters.
     *
     * <h2>The measurement that put this here</h2>
     *
     * <p>A draft held {@code quantity = 0} and the tooltip read:</p>
     *
     * <pre>FILLED  quantity = 0   from: Datum: 20.12.2026.</pre>
     *
     * <p>{@code "20.12.2026".contains("0")} is perfectly true, and perfectly useless. The same trap
     * waits for every short number: a quantity of {@code 5} matches any line with a five in it, and
     * the user is shown a citation that has nothing to do with the value.</p>
     *
     * <p>So a numeric value must stand on its own - not be flanked by a digit, a decimal point or a
     * comma. {@code 1500} is then found in {@code "Total 1500 RSD"} but not inside {@code "21500"}
     * nor inside {@code "1500.75"}, where it is part of a different number.</p>
     *
     * <h2>Familiar analogy</h2>
     *
     * <p>Searching a phone book for "Ann" and being shown "Johannsen". The letters are all there,
     * in order; the name is not.</p>
     *
     * @param line      one line of the document
     * @param rendering the spelling being looked for
     * @return {@code true} when the line states that value
     */
    private static boolean holdsValue(String line, String rendering) {
        if (!looksNumeric(rendering)) {
            return line.contains(rendering);
        }
        int from = 0;
        int at;
        while ((at = line.indexOf(rendering, from)) >= 0) {
            boolean clearBefore = at == 0 || !glued(line.charAt(at - 1));
            int after = at + rendering.length();
            boolean clearAfter = after >= line.length() || !glued(line.charAt(after));
            if (clearBefore && clearAfter) {
                return true;
            }
            from = at + 1;
        }
        return false;
    }

    /** @param s a rendering @return whether it is made only of digits and number punctuation */
    private static boolean looksNumeric(String s) {
        boolean anyDigit = false;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (Character.isDigit(c)) {
                anyDigit = true;
            } else if (c != '.' && c != ',' && c != '-' && c != ' ') {
                return false;
            }
        }
        return anyDigit;
    }

    /** @param c a neighbouring character @return whether it would make the match part of a bigger number */
    private static boolean glued(char c) {
        return Character.isDigit(c) || c == '.' || c == ',';
    }
    /**
     * Every spelling of a value that a document might plausibly use, so the line it came from can
     * be found and shown to the user.
     *
     * <h2>Why this method decides whether the feature is trustworthy</h2>
     * <p>A field the engine filled wears an amber bar meaning "a machine put this here, check it",
     * and the tooltip is <em>how</em> it is checked: it shows the line of the document the value
     * was read from. {@link #locate(String, Object)} finds that line by searching for the value.
     * But it holds a {@code LocalDate} of {@code 2026-12-25} while the page says
     * {@code 25.12.2026.}, and a {@code BigDecimal} of {@code 3500.0} while the page says
     * {@code 3.500,00}. Searched in its Java spelling alone, neither is ever found.</p>
     *
     * <p>Measured on the Serbian invoice {@code faktura_djordjevic.docx}: all eight fields were
     * filled correctly, and <b>five of eight tooltips said nothing</b>. Extraction was never the
     * problem - the means of checking it was. So the fix belongs here, in how a value is spelled
     * for the search, and not in the model or the prompt.</p>
     *
     * <h2>Familiar analogy</h2>
     * <p>Looking for a colleague named Đorđe in a building directory. He is listed as "Djordje",
     * "G. Đorđević" and "Đ. Đorđević", and searching only for "Đorđe" finds none of them. You do
     * not change his name; you try the spellings the directory is likely to use.</p>
     *
     * @param value the value a field was filled with
     * @return the spellings to search for, most exact first
     */
    private static List<String> renderings(Object value) {
        List<String> forms = new ArrayList<>();
        forms.add(String.valueOf(value));

        if (value instanceof BigDecimal amount) {
            forms.add(amount.toPlainString());
            // setScale(2, UNNECESSARY) throws when the value already has more than two decimals,
            // and that exception would travel up through fill() and lose the whole document. Adding
            // decimals is always exact, so the guard is the scale itself, not a rounding mode.
            if (amount.scale() <= 2) {
                forms.add(amount.setScale(2, java.math.RoundingMode.UNNECESSARY).toPlainString());
            }
        }

        // Every number, not only BigDecimal. Measured on the second form: a price declared as a
        // Double arrived as 12400.0 while the offer said 12.400,00, and because only BigDecimal was
        // spelled out, the tooltip went dark on money all over again. A Double that happens to be
        // whole also has to be tried without its ".0", or 48.0 never matches "48 kom".
        if (value instanceof Number number && !(value instanceof java.math.BigInteger)) {
            double d = number.doubleValue();
            if (d == Math.rint(d) && !Double.isInfinite(d)) {
                forms.add(String.valueOf((long) d));                     // 12400
            }
            // %f refuses an Integer outright, so whole numbers must be widened first. A BigDecimal
            // is passed through as itself: going via double would quietly lose digits on exactly
            // the values - large amounts of money - where it matters most.
            Object formattable = value instanceof BigDecimal ? value : Double.valueOf(d);
            if (!Double.isNaN(d) && !Double.isInfinite(d)) {
                forms.add(String.format(Locale.US, "%,.2f", formattable));        // 12,400.00
                forms.add(String.format(Locale.GERMANY, "%,.2f", formattable));   // 12.400,00
                forms.add(String.format(Locale.GERMANY, "%.2f", formattable));    // 12400,00
                forms.add(String.format(Locale.US, "%.2f", formattable));         // 12400.00
            }
        }

        if (value instanceof LocalDate date) {
            // 25.12.2026. - Serbian writing puts a full stop after the year, so the dotted form is
            // tried both ways. The padded form is listed before the short one because a document
            // that writes 05.03.2026 would also match "5.3.2026" nowhere, while the reverse holds.
            forms.add(date.format(DateTimeFormatter.ofPattern("dd.MM.yyyy.")));
            forms.add(date.format(DateTimeFormatter.ofPattern("dd.MM.yyyy")));
            forms.add(date.format(DateTimeFormatter.ofPattern("d.M.yyyy.")));
            forms.add(date.format(DateTimeFormatter.ofPattern("d.M.yyyy")));
            forms.add(date.format(DateTimeFormatter.ofPattern("dd/MM/yyyy")));
            forms.add(date.format(DateTimeFormatter.ofPattern("MM/dd/yyyy")));
            forms.add(date.format(DateTimeFormatter.ofPattern("d MMMM yyyy", Locale.US)));
        }
        return forms;
    }
}
