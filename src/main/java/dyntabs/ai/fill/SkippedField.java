package dyntabs.ai.fill;

/**
 * One field the AI did <b>not</b> fill, and the reason, in a sentence meant for the user.
 *
 * <h2>Why a skipped field needs a type of its own</h2>
 * <p>Because the alternative is silence, and silence is indistinguishable from "the document had
 * nothing to say about this" and from "we had a bug". A form that comes back with two fields empty
 * and no explanation sends the user hunting through a PDF for something that may not be in it.</p>
 *
 * <pre>{@code
 * new SkippedField("customer", "no customer matches \"Test Client\"")
 * new SkippedField("note",     "the document does not mention it")
 * }</pre>
 *
 * <p>Those two reasons are different in kind, and the user needs to tell them apart. The first says
 * <i>look at your customer list</i>. The second says <i>type it yourself, nothing is wrong</i>.</p>
 *
 * <h2>Familiar analogy</h2>
 * <p>A form returned by a clerk with two boxes blank and no note is a form you have to re-read from
 * the top. The same form with "no such customer on file" and "not stated in your letter" pencilled in
 * the margin takes ten seconds.</p>
 *
 * <h2>The rule this type exists to enforce</h2>
 * <p>A property the document does not mention stays empty. The assistant does not write a plausible
 * note, and does not infer a due date because the form has a slot for one. A model that guesses once
 * and is caught spends all of its credibility at once, and never gets it back.</p>
 *
 * @param componentId the plain id of the JSF component that was left alone: {@code "note"}
 * @param reason      why, written for the person looking at the form rather than for a log file
 * @author svetozar.radojcin
 * @see FilledField
 * @see FillResult
 */
public record SkippedField(String componentId, String reason) {
}
