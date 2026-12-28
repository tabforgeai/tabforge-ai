package dyntabs.ai.fill;

import java.util.List;

/**
 * Everything one dropped document did to one form: what was filled, and what was deliberately not.
 *
 * <h2>Why the two lists travel together</h2>
 * <p>They could have been separate return values, and then a caller in a hurry would use the first
 * and drop the second. The result would be a form that looks finished with two fields quietly empty
 * — exactly the failure the whole design is built to avoid. Keeping them in one object means the
 * omission has to be an explicit choice rather than an oversight.</p>
 *
 * <p>{@link #summary(String)} goes one step further: the sentence that admits what was skipped is
 * produced <b>by the result itself</b>, so no caller can quietly leave that part out.</p>
 *
 * <h2>What this looks like for our test document</h2>
 * <p>Dropping {@code invoice_0000001.pdf} on the <i>New invoice</i> form, before the demo has a
 * customer called "Test Client":</p>
 *
 * <pre>{@code
 * result.summary("invoice_0000001.pdf")
 *
 * Filled 6 of 8 fields from invoice_0000001.pdf.
 * customer was left empty - no customer matches "Test Client".
 * note was left empty - the document does not mention it.
 * }</pre>
 *
 * <h2>Familiar analogy</h2>
 * <p>A good accountant hands back your tax form with a covering note: three boxes filled, two left
 * because the receipts are missing. A bad one hands back the form. Both did the same amount of work;
 * only one of them told you where you stand.</p>
 *
 * <h2>Known limitation, stated rather than hidden</h2>
 * <p>{@link #summary(String)} names fields by component id ({@code "note"}), not by the label the
 * user sees ({@code "Note"}). Those usually read alike and sometimes do not. Mapping ids to labels
 * means reading the component tree, which belongs with the filling step and not here; until then the
 * id is used verbatim rather than being guessed at.</p>
 *
 * @param filled  the fields that were given a value, each carrying the text it came from
 * @param skipped the fields deliberately left alone, each carrying the reason
 * @author svetozar.radojcin
 * @see FilledField
 * @see SkippedField
 */
public record FillResult(List<FilledField> filled, List<SkippedField> skipped) {

    /**
     * Compact constructor; both lists are made unmodifiable so a result cannot be edited after the
     * fact by whoever happens to receive it.
     *
     * @param filled  the filled fields
     * @param skipped the skipped fields
     */
    public FillResult {
        filled = List.copyOf(filled);
        skipped = List.copyOf(skipped);
    }

    /**
     * How many fields were considered in all.
     *
     * @return filled plus skipped
     */
    public int total() {
        return filled.size() + skipped.size();
    }

    /**
     * The sentence shown in the chat panel, including every field that was left empty and why.
     *
     * <p>This method is the reason {@code FillResult} is not a pair of lists: the admission is built
     * in. A caller that shows the summary cannot show only the good half of it.</p>
     *
     * @param documentName the file the user dropped, e.g. {@code "invoice_0000001.pdf"}
     * @return one line naming the count, then one line per skipped field
     */
    public String summary(String documentName) {
        StringBuilder text = new StringBuilder()
                .append("Filled ").append(filled.size())
                .append(" of ").append(total())
                .append(" fields from ").append(documentName).append('.');

        for (SkippedField field : skipped) {
            text.append('\n').append(field.componentId())
                .append(" was left empty - ").append(field.reason()).append('.');
        }
        return text.toString();
    }
}
