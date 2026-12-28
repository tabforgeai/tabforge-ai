package dyntabs.ai.fill;

import java.util.Objects;
import java.util.Optional;

/**
 * What a {@link FillResolver} found: a value, nothing, or too much.
 *
 * <h2>Why three outcomes and not two</h2>
 * <p>A lookup that answers only "here is the value" or "no value" forces the one dangerous case —
 * several matches — into one of those two boxes. Put it in the first and the resolver silently picks
 * a row; put it in the second and the user is told "no customer matches Acme" while staring at two
 * customers called Acme. Neither is true, and the first is how a drop-to-fill feature bills the wrong
 * company.</p>
 *
 * <table>
 *   <caption>The three answers and what each one causes</caption>
 *   <tr><th>Factory</th><th>The field gets</th><th>What the user is told</th></tr>
 *   <tr><td>{@link #of}</td><td>the value</td><td>nothing; the field is marked as AI-filled</td></tr>
 *   <tr><td>{@link #notFound}</td><td>nothing</td><td>"no customer matches 'Test Client'"</td></tr>
 *   <tr><td>{@link #ambiguous}</td><td>nothing</td><td>"2 customers match 'Acme' — choose one"</td></tr>
 * </table>
 *
 * <h2>Familiar analogy</h2>
 * <p>A librarian asked for "that blue book on Rome" can hand you the book, say she has none, or say
 * she has four. The fourth possible behaviour — handing you whichever blue book is nearest and saying
 * nothing — is the one no librarian would consider and the one software does by default.</p>
 *
 * <h2>Why the accessor returns an Optional</h2>
 * <p>{@link #value()} gives an {@link Optional} rather than throwing when there is nothing. A caller
 * that forgets to check a boolean first gets an empty {@code Optional} and a compiler nudging it
 * toward handling the case, instead of an exception at the worst moment. The same reasoning the
 * decision API follows with {@code OptionalDouble}.</p>
 *
 * @param <T> the type the form field stores
 * @author svetozar.radojcin
 * @see FillResolver
 */
public final class Resolution<T> {

    /** Which of the three answers this is. */
    public enum Outcome {
        /** Exactly one match; {@link Resolution#value()} holds it. */
        RESOLVED,
        /** No match at all. The field stays empty and {@link Resolution#reason()} says so. */
        NOT_FOUND,
        /** More than one match. The field stays empty; choosing is the user's to do, not ours. */
        AMBIGUOUS
    }

    private final Outcome outcome;
    private final T value;
    private final String label;
    private final String reason;

    private Resolution(Outcome outcome, T value, String label, String reason) {
        this.outcome = outcome;
        this.value = value;
        this.label = label;
        this.reason = reason;
    }

    /**
     * Exactly one match was found.
     *
     * @param value the key the form field stores, e.g. {@code 4711}; must not be {@code null}
     * @param label how that match reads to a human, e.g. {@code "Test Client"} — shown in the
     *              tooltip beside the filled field, because {@code 4711} tells the user nothing
     * @param <T>   the type the form field stores
     * @return a resolved result
     * @throws NullPointerException if {@code value} is {@code null} — a resolver that means "nothing"
     *                              says {@link #notFound} rather than {@code of(null, ...)}
     */
    public static <T> Resolution<T> of(T value, String label) {
        Objects.requireNonNull(value, "value: use notFound(reason) to report that nothing matched");
        return new Resolution<>(Outcome.RESOLVED, value, label, null);
    }

    /**
     * Nothing matched.
     *
     * @param reason a sentence shown to the user, written for them and not for a log file:
     *               {@code "no customer matches \"Test Client\""}
     * @param <T>    the type the form field stores
     * @return an unresolved result
     */
    public static <T> Resolution<T> notFound(String reason) {
        return new Resolution<>(Outcome.NOT_FOUND, null, null, reason);
    }

    /**
     * Several things matched, so the choice belongs to the user.
     *
     * @param reason a sentence shown to the user, saying how many and what was searched for:
     *               {@code "2 customers match \"Acme\" — choose one"}
     * @param <T>    the type the form field stores
     * @return an unresolved result
     */
    public static <T> Resolution<T> ambiguous(String reason) {
        return new Resolution<>(Outcome.AMBIGUOUS, null, null, reason);
    }

    /**
     * The value for the form field, present only when exactly one thing matched.
     *
     * @return the value, or empty for {@link Outcome#NOT_FOUND} and {@link Outcome#AMBIGUOUS}
     */
    public Optional<T> value() {
        return Optional.ofNullable(value);
    }

    /**
     * The human-readable form of the match, for the tooltip beside the filled field.
     *
     * @return the label, or empty when nothing was resolved
     */
    public Optional<String> label() {
        return Optional.ofNullable(label);
    }

    /**
     * Why the field was left empty, as a sentence to show the user.
     *
     * @return the reason, or empty when the value did resolve
     */
    public Optional<String> reason() {
        return Optional.ofNullable(reason);
    }

    /**
     * Which of the three answers this is.
     *
     * @return the outcome; never {@code null}
     */
    public Outcome outcome() {
        return outcome;
    }

    /**
     * Whether the form field may be filled from this result.
     *
     * @return {@code true} only for {@link Outcome#RESOLVED}
     */
    public boolean isResolved() {
        return outcome == Outcome.RESOLVED;
    }

    @Override
    public String toString() {
        return isResolved()
                ? "Resolution[RESOLVED value=" + value + ", label=" + label + "]"
                : "Resolution[" + outcome + " reason=" + reason + "]";
    }
}
