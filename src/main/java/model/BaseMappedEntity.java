package model;

import jakarta.persistence.MappedSuperclass;

/**
 * Deprecated alias for {@link dyntabs.model.BaseMappedEntity}, kept so that upgrading to 4.1.0
 * breaks nobody.
 *
 * <p>The analogy: a building that changed its street address leaves a card on the old door saying
 * where it went. Anyone who already knows the old address still arrives; new visitors are given the
 * new one; the card comes down once everybody has moved on.</p>
 *
 * <h2>Why the move happened</h2>
 *
 * <p>This class used to live in the root package {@code model} — a name that almost every Jakarta EE
 * application also uses for its own domain classes. Two jars contributing classes to one package is
 * a "split package": it works on an ordinary WAR classpath, fails outright under JPMS, and quietly
 * puts library internals and application entities in the same access scope. Since this class had no
 * users yet, the name was corrected before it acquired any.</p>
 *
 * <h2>What to do</h2>
 *
 * <p>Change the import and nothing else — the behaviour is identical, because this class adds
 * nothing to its parent:</p>
 *
 * <pre>{@code
 * - import model.BaseMappedEntity;
 * + import dyntabs.model.BaseMappedEntity;
 * }</pre>
 *
 * <p>An existing {@code AppBaseEntity extends BaseMappedEntity} keeps compiling and keeps behaving
 * exactly as before until then. Note that an entity extending this alias and an entity extending
 * {@link dyntabs.model.BaseMappedEntity} are different concrete classes, so they never compare as
 * equal to each other — which matters only if a single application somehow uses both.</p>
 *
 * @deprecated since 4.1.0, and scheduled for removal in 5.0.0 along with the root {@code security}
 *             package. Use {@link dyntabs.model.BaseMappedEntity}.
 * @see dyntabs.model.BaseMappedEntity
 */
@Deprecated(since = "4.1.0", forRemoval = true)
@MappedSuperclass
public abstract class BaseMappedEntity extends dyntabs.model.BaseMappedEntity {
    // Deliberately empty. Every member, including equals, is inherited unchanged, so an application
    // that still extends this name gets byte-for-byte the behaviour it had in 4.0.x.
}
