package dyntabs.ai.assistant;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import jakarta.ejb.Stateless;
import jakarta.enterprise.context.ApplicationScoped;

import dyntabs.ai.annotation.EasyTool;

/**
 * A container proxy must not cost the model its parameter names.
 *
 * <p>Found by measurement, not by reading: the demo's assistant described {@code OrderService} tools
 * as {@code findOrder({orderId})} but {@code InventoryService} tools as
 * {@code checkStock({arg0, arg1})}. Both classes were compiled with {@code -parameters}, and the
 * deployed bytecode of both carried {@code MethodParameters}. The difference was the scope:
 * {@code OrderService} is {@code @Stateless}, the others are {@code @ApplicationScoped}. The
 * introspector unwrapped the EJB proxy and not the CDI one, so for CDI beans it read the generated
 * override — compiled at runtime, with no parameter names.</p>
 *
 * <p>These tests use a hand-written subclass in place of a real container proxy. That is enough,
 * because the unit under test is the decision about <em>which class to read</em>.</p>
 */
@DisplayName("Container proxies and parameter names")
class ProxyUnwrappingTest {

    @ApplicationScoped
    public static class InventoryService {
        @EasyTool("Checks whether the requested quantity of a product is in stock")
        public boolean checkStock(String prodName, int quantity) {
            return true;
        }
    }

    @Stateless
    public static class OrderService {
        @EasyTool("Finds an order by its ID")
        public String findOrder(String orderId) {
            return "order " + orderId;
        }
    }

    /** Not a bean at all: an ordinary POJO handed straight to the builder. */
    public static class PlainPojo {
        @EasyTool("Does something.")
        public String act(String what) {
            return what;
        }
    }

    /** A deliberate, legitimate subclass — not a proxy. */
    public static class SpecialPojo extends PlainPojo {
    }

    /** Stands in for what Weld generates for a normal-scoped bean. */
    public static class InventoryService$Proxy$_$$_WeldClientProxy extends InventoryService {
        @Override
        public boolean checkStock(String prodName, int quantity) {
            return super.checkStock(prodName, quantity);
        }
    }

    /** Stands in for an EJB proxy, which already worked. */
    public static class OrderService$Proxy extends OrderService {
    }

    @Test
    @DisplayName("a CDI proxy resolves to the real bean class, as an EJB proxy always did")
    void cdiProxyIsUnwrappedToo() {
        assertThat(ToolIntrospector.resolveTargetClass(new InventoryService$Proxy$_$$_WeldClientProxy()))
                .isEqualTo(InventoryService.class);
        assertThat(ToolIntrospector.resolveTargetClass(new OrderService$Proxy()))
                .isEqualTo(OrderService.class);
    }

    @Test
    @DisplayName("an unproxied bean resolves to itself")
    void plainBeanResolvesToItself() {
        assertThat(ToolIntrospector.resolveTargetClass(new InventoryService()))
                .isEqualTo(InventoryService.class);
        assertThat(ToolIntrospector.resolveTargetClass(new PlainPojo())).isEqualTo(PlainPojo.class);
    }

    @Test
    @DisplayName("a subclass of a plain class is left alone — only bean classes are unwrapped")
    void anOrdinarySubclassIsNotUnwrapped() {
        assertThat(ToolIntrospector.resolveTargetClass(new SpecialPojo())).isEqualTo(SpecialPojo.class);
    }

    @Test
    @DisplayName("the tool is still discovered through the proxy, from the real class")
    void toolIsDiscoveredThroughTheProxy() {
        List<ToolMethod> tools =
                ToolIntrospector.introspect(new InventoryService$Proxy$_$$_WeldClientProxy());

        assertThat(tools).hasSize(1);
        assertThat(tools.get(0).specification().name()).isEqualTo("checkStock");
        assertThat(tools.get(0).method().getDeclaringClass())
                .as("the method must come from the bean class, which has the parameter names")
                .isEqualTo(InventoryService.class);
    }
}
