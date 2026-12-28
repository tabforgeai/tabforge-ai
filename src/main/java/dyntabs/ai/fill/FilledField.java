package dyntabs.ai.fill;

/**
 * One field the AI filled, and the text it read the value from.
 *
 * <h2>Why there is no confidence score here</h2>
 * <p>The obvious design is a percentage: "87% sure". We do not offer one, and the reason is not
 * modesty — <b>we cannot compute it</b>. A real confidence needs token log-probabilities, and the
 * providers this project supports do not return them; verified on Groq. Any number we printed would
 * be invented, and an invented number beside a money field is the most dishonest thing that could be
 * on the screen.</p>
 *
 * <p>What we can show is a fact: the exact text the value came from.</p>
 *
 * <pre>{@code
 * new FilledField("issueDate", LocalDate.of(2026, 12, 25), "Date of Issue 2026-12-25")
 * new FilledField("totalAmount", new BigDecimal("1500.00"), "Amount Due (USD) $1,500.00")
 * }</pre>
 *
 * <p>The second one is the whole argument in one line. The field shows {@code 1500.00}; the tooltip
 * shows {@code $1,500.00}. A human glancing at the pair sees in half a second that the thousands
 * separator was handled — and would see just as fast if it had not been, and the field said
 * {@code 150000}.</p>
 *
 * <h2>Familiar analogy</h2>
 * <p>A quoted figure in a serious report carries a footnote naming the page it came from. It does not
 * carry "we are fairly sure about this one". The footnote lets you check in five seconds; the
 * reassurance lets you check never.</p>
 *
 * <h2>The marker disappears when the user edits the field</h2>
 * <p>The UI marks a filled field and hangs {@link #sourceText()} on it as a tooltip. The moment the
 * user types in that field the marker is removed and does not come back. From then on the value is
 * theirs, and a badge still claiming the AI filled it would be a lie about authorship — the kind that
 * costs an afternoon when two people argue over who entered the wrong amount.</p>
 *
 * @param componentId the plain id of the JSF component, as written in the XHTML: {@code "issueDate"}
 * @param value       the converted value the field will hold — already a {@code LocalDate}, a
 *                    {@code BigDecimal} or a resolved id, never the raw document text
 * @param sourceText  the snippet of the document the value was read from, shown as a tooltip; never
 *                    {@code null} and never a paraphrase, because its only job is to be checkable
 * @author svetozar.radojcin
 * @see SkippedField
 * @see FillResult
 */
public record FilledField(String componentId, Object value, String sourceText) {
}
