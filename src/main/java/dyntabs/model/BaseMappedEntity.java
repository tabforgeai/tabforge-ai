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
 * <p><b>Known limitations, stated rather than hidden.</b> This class overrides {@code equals} and
 * does not override {@code hashCode}, so instances do not behave correctly in a {@code HashSet} or
 * as {@code HashMap} keys — which includes a {@code @OneToMany} collection mapped as a {@code Set}.
 * It also compares concrete class names, so an entity and a lazily loaded provider proxy of the
 * same row compare as different. Both are worth fixing before this class is relied on; neither is
 * fixed here, because changing identity semantics is a decision, not a move.</p>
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
}
