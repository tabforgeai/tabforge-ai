package dyntabs.ai.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import dev.langchain4j.agent.tool.ToolExecutionRequest;
import dev.langchain4j.data.message.AiMessage;
import dev.langchain4j.model.chat.ChatModel;
import dev.langchain4j.model.chat.request.ChatRequest;
import dev.langchain4j.model.chat.response.ChatResponse;

import dyntabs.ai.EasyAI;
import dyntabs.ai.annotation.EasyGuard;
import dyntabs.ai.annotation.EasyTool;

/**
 * The same guarantees as {@link EasyGuardWiringTest}, for {@code EasyAI.agent()}.
 *
 * <p>Written as its own class rather than folded in, because this is where a silent gap would have
 * been worst. An agent chooses its own tool calls in a loop: a tool left visible is not a tool that
 * might be called, it is a tool that will be. An {@code @EasyGuard} that quietly did nothing here
 * would be more dangerous than no annotation at all, since the developer believes they are
 * protected.</p>
 */
@DisplayName("@EasyGuard wiring — agent")
class EasyGuardAgentWiringTest {

    /** Stands in for an application's business bean: one open tool, one guarded. */
    public static class OrderService {

        boolean creditNoteRan = false;

        @EasyTool("Returns the order with the given id.")
        public String getOrder(String orderId) {
            return "order " + orderId;
        }

        @EasyTool("Issues a credit note that reverses an invoice.")
        @EasyGuard(roles = "FINANCE_MANAGER")
        public String issueCreditNote(String orderId) {
            creditNoteRan = true;
            return "reversed " + orderId;
        }
    }

    /** A guard naming no role — a mistake the build must refuse here too. */
    public static class MisconfiguredService {
        @EasyTool("Does something sensitive.")
        @EasyGuard(roles = {})
        public String sensitive() {
            return "done";
        }
    }

    /** Records the tools it was offered, then answers in plain text. */
    static final class RecordingModel implements ChatModel {

        final List<String> offeredTools = new ArrayList<>();

        @Override
        public ChatResponse doChat(ChatRequest request) {
            request.toolSpecifications().forEach(spec -> offeredTools.add(spec.name()));
            return ChatResponse.builder().aiMessage(AiMessage.from("ok")).build();
        }
    }

    /** Asks for the guarded tool by name, whether or not it was offered. */
    static final class ModelThatDemandsTheGuardedTool implements ChatModel {

        private int turn = 0;

        @Override
        public ChatResponse doChat(ChatRequest request) {
            if (turn++ == 0) {
                ToolExecutionRequest call = ToolExecutionRequest.builder()
                        .id("1")
                        .name("issueCreditNote")
                        .arguments("{\"orderId\":\"ORD-004\"}")
                        .build();
                return ChatResponse.builder().aiMessage(AiMessage.from(List.of(call))).build();
            }
            return ChatResponse.builder().aiMessage(AiMessage.from("done")).build();
        }
    }

    @Test
    @DisplayName("an agent is not offered a guarded tool its caller may not use")
    void guardedToolIsAbsentForACallerWithoutTheRole() {
        RecordingModel model = new RecordingModel();

        EasyAI.agent()
                .withChatModel(model)
                .withServices(new OrderService())
                .withRoles(role -> false)
                .build()
                .execute("reverse the invoice for ORD-004");

        assertThat(model.offeredTools).containsExactly("getOrder");
    }

    @Test
    @DisplayName("an agent whose caller holds the role is offered both tools")
    void guardedToolIsOfferedToACallerWithTheRole() {
        RecordingModel model = new RecordingModel();

        EasyAI.agent()
                .withChatModel(model)
                .withServices(new OrderService())
                .withRoles("FINANCE_MANAGER"::equals)
                .build()
                .execute("reverse the invoice for ORD-004");

        assertThat(model.offeredTools).containsExactlyInAnyOrder("getOrder", "issueCreditNote");
    }

    @Test
    @DisplayName("with no role source the guarded tool is hidden from the agent too")
    void noRoleSourceMeansHidden() {
        RecordingModel model = new RecordingModel();

        EasyAI.agent()
                .withChatModel(model)
                .withServices(new OrderService())
                .build()
                .execute("reverse the invoice for ORD-004");

        assertThat(model.offeredTools).containsExactly("getOrder");
    }

    @Test
    @DisplayName("a guarded tool the agent demands anyway does not reach the method")
    void guardedMethodDoesNotRunForACallerWithoutTheRole() {
        OrderService tools = new OrderService();

        EasyAI.agent()
                .withChatModel(new ModelThatDemandsTheGuardedTool())
                .withServices(tools)
                .withRoles(role -> false)
                .build()
                .execute("reverse the invoice for ORD-004");

        assertThat(tools.creditNoteRan)
                .as("the guarded business method must not have been invoked")
                .isFalse();
    }

    @Test
    @DisplayName("the same demand runs normally for a caller who holds the role")
    void guardedMethodRunsForACallerWithTheRole() {
        OrderService tools = new OrderService();

        EasyAI.agent()
                .withChatModel(new ModelThatDemandsTheGuardedTool())
                .withServices(tools)
                .withRoles("FINANCE_MANAGER"::equals)
                .build()
                .execute("reverse the invoice for ORD-004");

        assertThat(tools.creditNoteRan).isTrue();
    }

    @Test
    @DisplayName("@EasyGuard with no roles fails the agent build as well")
    void emptyGuardFailsTheBuild() {
        assertThatThrownBy(() -> EasyAI.agent()
                .withChatModel(new RecordingModel())
                .withServices(new MisconfiguredService())
                .build())
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("declares no roles")
                .hasMessageContaining("sensitive");
    }
}
