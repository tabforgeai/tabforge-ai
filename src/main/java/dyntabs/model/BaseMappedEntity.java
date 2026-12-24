package dyntabs.model;

import java.io.Serializable;

import jakarta.persistence.MappedSuperclass;

/**
 * A JPA {@code @MappedSuperclass} that gives every entity in an application the same notion of
 * identity, without deciding how its primary key is generated.
 *
 * <p>The analogy: this class says "every member of this club is identified by a membership number,
 * and two members are the same person when their numbers match". It deliberately refuses to say
 * where the numbers come from — a sequence, an identity column, a table generator — because that is
 * the application's business and differs per database.</p>
 *
 * <h2>How an application uses it</h2>
 *
 * <p>Subclass it once per application, add the id field with whatever generation strategy the
 * schema uses, and have every entity extend that subclass rather than this one:</p>
 *
 * <pre>{@code
 * @MappedSuperclass
 * public class AppBaseEntity extends BaseMappedEntity {
 *
 *     @Id
 *     @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "invoice_seq_id")
 *     @SequenceGenerator(name = "invoice_seq_id", allocationSize = 1)
 *     private Integer id;
 *
 *     @Override
 *     public Integer getId() {
 *         return id;
 *     }
 *
 *     @Override
 *     public void setId(Integer id) {
 *         this.id = id;
 *     }
 * }
 * }</pre>
 *
 * <p>Every JPA entity then extends {@code AppBaseEntity}, and identity behaves the same way across
 * the whole model.</p>
 *
 * <h2>What equality means here</h2>
 *
 * <p>Two instances are equal when they are the same object, or when they are of the same concrete
 * class and carry the same non-null id. Two unsaved instances, both with a {@code null} id, are
 * therefore <em>not</em> equal — which is the conventional choice for JPA, because two rows that do
 * not exist yet are not the same row.</p>
 *
 * <h2>Why {@code hashCode} ignores the id</h2>
 *
 * <p>{@code hashCode} is derived from the concrete class name alone, never from the id. That looks
 * wrong until you follow one entity through a transaction:</p>
 *
 * <pre>{@code
 * Invoice invoice = new Invoice();        // id == null
 * Set<Invoice> batch = new HashSet<>();
 * batch.add(invoice);                     // filed in the bucket for hash H
 * em.persist(invoice);                    // the provider assigns id = 4711
 * batch.contains(invoice);                // looks in the bucket for hash H
 * }</pre>
 *
 * <p>Had the hash included the id, {@code persist} would have moved the entity's hash while it sat
 * in the set, and {@code contains} would search the wrong bucket — reporting that the set does not
 * hold an object it demonstrably does. A hash that cannot change during an object's life is the
 * only kind a mutable primary key allows. Using the class <em>name</em> rather than the class object
 * is deliberate too: it is exactly what {@link #equals(Object)} compares, so the two agree even in
 * the odd case of the same entity class loaded by two class loaders.</p>
 *
 * <h2>Known limitation, stated rather than hidden</h2>
 *
 * <p>{@code equals} compares concrete class names, so an entity and a lazily loaded provider proxy
 * of the same row compare as <em>different</em>. This bites Hibernate, which generates a proxy
 * subclass; it does not bite EclipseLink, which weaves the entity class itself.</p>
 *
 * <p><b>Do not "fix" it with the usual recipe.</b> The common advice is to accept anything mutually
 * assignable, so that a proxy subclass passes. That recipe breaks transitivity, which was measured,
 * not assumed:</p>
 *
 * <pre>{@code
 * Order        o = new Order(5);
 * SpecialOrder s = new SpecialOrder(5);   // extends Order
 * RushOrder    r = new RushOrder(5);      // extends Order
 *
 * o.equals(s)  ->  true
 * o.equals(r)  ->  true
 * s.equals(r)  ->  false                  // transitivity demands true
 * }</pre>
 *
 * <p>An intransitive {@code equals} is worse than the limitation it removes: it fails silently,
 * inside collections, long after the code that caused it. A real fix needs the provider's own
 * un-proxying call, which is not portable JPA, so it belongs in the application's subclass where the
 * provider is known — not here.</p>
 *
 * @author DynTabs
 * @since 4.1.0 (moved from the root package {@code model}, which collided with the package name
 *        almost every application uses for its own domain classes)
 */
@MappedSuperclass
public abstract class BaseMappedEntity implements Serializable {

    /**
     * Returns the primary key, as defined by the application's own subclass.
     *
     * @return the primary key, or {@code null} for an entity that has not been persisted yet
     */
    public abstract Integer getId();

    /**
     * Sets the primary key.
     *
     * @param id the primary key to assign
     */
    public abstract void setId(Integer id);

    /**
     * Compares by concrete class and primary key.
     *
     * @param o the object to compare with
     * @return {@code true} for the same object, or for the same concrete class with equal non-null
     *         ids; {@code false} otherwise, including when either id is {@code null}
     */
    @Override
    public boolean equals(Object o) {

        // The object compared with itself is always equal, including before it has an id.
        if (o == this) {
            return true;
        }

        if (!(o instanceof BaseMappedEntity)) {
            return false;
        }

        BaseMappedEntity other = (BaseMappedEntity) o;

        if (!other.getClass().getName().equals(this.getClass().getName())) {
            // Different concrete classes are different entities even when both are
            // BaseMappedEntity instances and both ids happen to match.
            return false;
        }

        return (this.getId() != null) && (other.getId() != null)
                && (this.getId().longValue() == other.getId().longValue());
    }

    /**
     * Returns a hash consistent with {@link #equals(Object)} and stable for the object's whole life.
     *
     * <p>Derived from the concrete class name only — never from the id, which the provider assigns
     * during {@code persist}. See the class JavaDoc for the transaction that makes an id-based hash
     * lose entities inside a {@code HashSet}.</p>
     *
     * <p>The cost is honest: every instance of one entity class hashes to the same bucket, so a
     * {@code HashSet} of a single entity type degrades to a linear scan. For the collection sizes JPA
     * entity graphs actually hold, that is a far better trade than a set that cannot find what it
     * contains.</p>
     *
     * @return the concrete class name's hash
     */
    @Override
    public int hashCode() {
        return getClass().getName().hashCode();
    }
}
