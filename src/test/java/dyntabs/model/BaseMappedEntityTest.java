package dyntabs.model;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Covers {@link BaseMappedEntity}, which was published for four major releases without a single
 * test, and the deprecated alias left behind at its old address in 4.1.0.
 */
@DisplayName("BaseMappedEntity")
class BaseMappedEntityTest {

    /** An entity at the new address. */
    static class Invoice extends BaseMappedEntity {
        private Integer id;

        Invoice(Integer id) {
            this.id = id;
        }

        @Override
        public Integer getId() {
            return id;
        }

        @Override
        public void setId(Integer id) {
            this.id = id;
        }
    }

    /** A second entity at the new address, to show that the class, not only the id, is compared. */
    static class Payment extends BaseMappedEntity {
        private Integer id;

        Payment(Integer id) {
            this.id = id;
        }

        @Override
        public Integer getId() {
            return id;
        }

        @Override
        public void setId(Integer id) {
            this.id = id;
        }
    }

    /** An entity written against the OLD address, exactly as a 4.0.x application would have it. */
    @SuppressWarnings("removal")
    static class LegacyInvoice extends model.BaseMappedEntity {
        private Integer id;

        LegacyInvoice(Integer id) {
            this.id = id;
        }

        @Override
        public Integer getId() {
            return id;
        }

        @Override
        public void setId(Integer id) {
            this.id = id;
        }
    }

    @Test
    @DisplayName("an instance equals itself, even before it has an id")
    void equalsItselfWithoutAnId() {
        Invoice unsaved = new Invoice(null);

        assertThat(unsaved).isEqualTo(unsaved);
    }

    @Test
    @DisplayName("same class and same id means the same row")
    void sameClassSameIdIsEqual() {
        assertThat(new Invoice(7)).isEqualTo(new Invoice(7));
    }

    @Test
    @DisplayName("same class and different ids are different rows")
    void sameClassDifferentIdIsNotEqual() {
        assertThat(new Invoice(7)).isNotEqualTo(new Invoice(8));
    }

    @Test
    @DisplayName("two unsaved instances are not equal, because two rows that do not exist are not one row")
    void twoNullIdsAreNotEqual() {
        assertThat(new Invoice(null)).isNotEqualTo(new Invoice(null));
    }

    @Test
    @DisplayName("the same id in a different entity class is a different row")
    void differentClassSameIdIsNotEqual() {
        assertThat(new Invoice(7)).isNotEqualTo(new Payment(7));
    }

    @Test
    @DisplayName("something that is not an entity at all is never equal")
    void foreignTypeIsNotEqual() {
        assertThat(new Invoice(7)).isNotEqualTo("7");
    }

    // --- the deprecated alias kept at the old address ---

    @Test
    @DisplayName("the old root-package name still exists and forwards to the new one")
    void oldNameStillForwards() {
        assertThat(model.BaseMappedEntity.class.getSuperclass()).isEqualTo(BaseMappedEntity.class);
    }

    @Test
    @DisplayName("the old name is marked deprecated for removal, so compilers warn about it")
    void oldNameIsDeprecatedForRemoval() {
        Deprecated marker = model.BaseMappedEntity.class.getAnnotation(Deprecated.class);

        assertThat(marker).as("@Deprecated on the alias").isNotNull();
        assertThat(marker.forRemoval()).isTrue();
        assertThat(marker.since()).isEqualTo("4.1.0");
    }

    @Test
    @DisplayName("an application still extending the old name keeps the identity it had in 4.0.x")
    void anEntityOnTheOldNameStillWorks() {
        assertThat(new LegacyInvoice(7)).isEqualTo(new LegacyInvoice(7));
        assertThat(new LegacyInvoice(7)).isNotEqualTo(new LegacyInvoice(8));
        assertThat(new LegacyInvoice(null)).isNotEqualTo(new LegacyInvoice(null));
    }
}
