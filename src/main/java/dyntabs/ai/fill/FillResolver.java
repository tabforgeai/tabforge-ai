package dyntabs.ai.fill;

/**
 * Turns a name read out of a document into the key a form field actually stores.
 *
 * <h2>The gap this closes</h2>
 * <p>{@code invoice_0000001.pdf} says {@code Billed To: Test Client}. The form's customer field is a
 * {@code selectOneMenu} whose value is a {@code Long} id — {@code 4711}. Hand the string
 * "Test Client" to that field and the JSF converter rejects it; the form is not filled, it is
 * broken.</p>
 *
 * <p>Bridging that gap is a database lookup, and a database lookup is <b>our</b> job, not the
 * model's. A language model asked to produce a customer id will produce something that looks like
 * one. It will be confident, it will be well-formatted, and there is no reason on earth for it to be
 * the right row.</p>
 *
 * <h2>Familiar analogy</h2>
 * <p>A courier reads "Marko Marković, Novi Sad" on a parcel. He does not invent a street number that
 * sounds plausible — he looks the address up, and if two Marko Markovićs live in Novi Sad he rings
 * the office rather than guessing. This interface is that lookup, and {@link Resolution} is what the
 * courier reports back.</p>
 *
 * <h2>What an implementation must not do</h2>
 * <p><b>Never return the first hit when several match.</b> That single shortcut is how a drop-to-fill
 * feature quietly bills the wrong customer. Three outcomes exist precisely so that "I found several"
 * is a first-class answer rather than a decision taken in silence:</p>
 *
 * <pre>{@code
 * @ApplicationScoped
 * public class CustomerResolver implements FillResolver<Long> {
 *
 *     @Inject CustomerCatalog customers;
 *
 *     @Override
 *     public Resolution<Long> resolve(String fromDocument) {
 *         List<Customer> hits = customers.findByNameLike(fromDocument);
 *         if (hits.size() == 1) {
 *             return Resolution.of(hits.get(0).getId(), hits.get(0).getName());
 *         }
 *         if (hits.isEmpty()) {
 *             return Resolution.notFound("no customer matches \"" + fromDocument + "\"");
 *         }
 *         return Resolution.ambiguous(hits.size() + " customers match \"" + fromDocument + "\"");
 *     }
 * }
 * }</pre>
 *
 * <p>A field whose value cannot be resolved is left <b>empty</b>, and the reason is shown to the user.
 * An empty field a person fills in is a small annoyance; a filled field holding the wrong customer is
 * an invoice sent to the wrong company.</p>
 *
 * <p><b>Status:</b> declaration only. Nothing calls this yet; the reader of
 * {@link FillField} arrives next. The worked-through design is in
 * {@code roadmap/drop-to-fill-phase1.md}.</p>
 *
 * @param <T> the type the form field stores — typically {@code Long} for an id, but anything the
 *            JSF converter accepts
 * @author svetozar.radojcin
 * @see Resolution
 * @see FillField
 */
@FunctionalInterface
public interface FillResolver<T> {

    /**
     * Looks up the value the form field should hold.
     *
     * <p>Called once per annotated property whose {@link FillField#resolver()} names this class, with
     * the text exactly as the document gave it — untrimmed of the oddities real documents carry
     * ("Test Client", "TEHNIKA DOO", "Acme Corp."). Normalising that text is part of the lookup, and
     * belongs here rather than in the caller, because only this class knows how its own data is
     * written.</p>
     *
     * @param fromDocument the value the model extracted; never {@code null} and never blank — a
     *                     property the document did not mention is skipped before a resolver is
     *                     consulted
     * @return what the lookup found; never {@code null}. Use {@link Resolution#of},
     *         {@link Resolution#notFound} or {@link Resolution#ambiguous}.
     */
    Resolution<T> resolve(String fromDocument);
}
