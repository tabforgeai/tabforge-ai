package dyntabs.ai.fill;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Ties one property of an extracted document to one field of a JSF form, so a dropped file can fill
 * the form the user is looking at.
 *
 * <h2>The scenario this exists for</h2>
 * <p>Marko opens <i>New invoice</i>, the dialog is empty, and he drops {@code invoice_0000001.pdf}
 * onto it — an invoice a supplier sent him:</p>
 *
 * <pre>
 *   Billed To      Date of Issue   Invoice Number   Amount Due (USD)
 *   Test Client    2026-12-25      0000001          $1,500.00
 *                  Due Date
 *                  2027-01-24
 *
 *   Description   Rate        Qty   Line Total
 *   laptop        $1,500.00   1     $1,500.00
 * </pre>
 *
 * <p>The form wants a {@code Long} customer id, two {@code LocalDate}s, a {@code BigDecimal} and a
 * currency from a fixed list. The document offers a company name, a price with a dollar sign and a
 * thousands separator, an invoice number whose leading zeros must survive, and a currency that never
 * appears on its own — only inside the label {@code Amount Due (USD)}. Closing that gap is what this
 * annotation is the first half of:</p>
 *
 * <pre>{@code
 * public class InvoiceDraft {
 *
 *     @FillField(component = "customer", resolver = CustomerResolver.class)
 *     private String customerName;          // "Test Client"
 *
 *     @FillField(component = "invoiceNumber")
 *     private String invoiceNumber;         // "0000001" - a String, deliberately: as a Long it is 1
 *
 *     @FillField(component = "issueDate")
 *     private LocalDate issueDate;          // 2026-12-25
 *
 *     @FillField(component = "currency", oneOf = { "USD", "EUR", "RSD" })
 *     private String currency;              // USD, read out of a label
 *
 *     @FillField(component = "totalAmount")
 *     private BigDecimal totalAmount;       // 1500.00, never 150000
 *
 *     @FillField(component = "note")
 *     private String note;                  // absent from this PDF -> stays null
 * }
 * }</pre>
 * <p>The same class is still an ordinary {@code EasyAI.extract(InvoiceDraft.class)} target. Filling is
 * not a rival of extraction, it is the stage after it, and these annotations are invisible to it.</p>
 *
 * <h2>Why the mapping is declared and never guessed</h2>
 * <p>Matching a value to a field by its label looks clever right up to the first form that has both
 * <i>Customer</i> and <i>Customer (billing)</i> — then it picks one of them, silently, and silently is
 * the worst way to be wrong. Matching by client id (<code>mainForm:invoiceDlg:customer</code>) means
 * nothing to a model and breaks the moment somebody rearranges the component tree. One annotation
 * costs a single line and cannot guess.</p>
 *
 * <h2>Familiar analogy</h2>
 * <p>A translator who knows both languages but not the form still cannot file your tax return. This
 * annotation is the line on the form that says which answer belongs in which box — the translator
 * supplies the words, the form says where they go.</p>
 *
 * <h2>The two companions, and the rules they carry</h2>
 * <ul>
 *   <li>{@code FillResolver} turns a name into a key. "Test Client" must become {@code 4711},
 *       which is a database lookup and therefore ours to do, not the model's to invent. It has three
 *       outcomes — resolved, not found, ambiguous — and <b>none of them is "take the first hit"</b>.
 *       A field whose name cannot be resolved is left empty and the reason is shown.</li>
 *   <li>{@code FilledField} records where a value came from: not a confidence percentage, which we
 *       cannot honestly compute (the providers we support return no logprobs), but the exact text the
 *       value was read from — {@code "Date of Issue 2026-12-25"}. The field is marked in the UI and carries
 *       that text as a tooltip, and <b>the marker disappears the moment the user edits the field</b>,
 *       because from then on the value is theirs.</li>
 * </ul>
 *
 * <h2>What is deliberately not done</h2>
 * <p>A property the document does not mention stays {@code null} and is reported as skipped. The
 * assistant says <i>"Note was left empty - the document does not mention it"</i> rather than
 * writing a plausible note. A model that invents a delivery date because the form asks for one spends
 * all of its credibility at once and never gets it back.</p>
 *
 * <p><b>Status:</b> declaration only. Nothing reads this annotation yet; the reader arrives with
 * Phase 1. The full worked-through design lives in {@code roadmap/drop-to-fill-phase1.md}.</p>
 *
 * @author svetozar.radojcin
 */
@Documented
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.FIELD)
public @interface FillField {

    /**
     * The id of the JSF component this property fills — the plain id as written in the XHTML
     * ({@code "issueDate"}), not the full client id. The resolver of the client id is the form, which
     * knows its own naming container; a hard-coded {@code mainForm:invoiceDlg:issueDate} would break on
     * the first time somebody moves the dialog.
     *
     * @return the component id
     */
    String component();

    /**
     * Turns the extracted text into the key the field actually stores, for a field backed by a code
     * list. Leave it unset when the extracted value is already what the field wants — a
     * {@code LocalDate} into a date picker needs no resolver.
     *
     * @return the resolver class, or {@code Void.class} when the extracted value needs no translation
     */
    Class<?> resolver() default Void.class;

    /**
     * The closed set of values this field accepts, for a fixed list that is not worth a database
     * lookup ({@code "EUR"}, {@code "RSD"}). A value outside the set is treated exactly like one the
     * resolver could not resolve: the field stays empty and the reason is shown.
     *
     * @return the allowed values, empty when the field is not a fixed list
     */
    String[] oneOf() default {};
}
