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
 * Covers what {@code @EasyGuard} actually does to an assistant: which tools the model is offered,
 * and what happens when it asks for one it was never shown.
 *
 * <p>No container and no provider. The catalog is observed directly — a {@link ChatModel} receives
 * the offered tools in its {@link ChatRequest}, so a recording model is a precise witness to what the
 * model could see. That is the claim worth testing: not that a call is refused, but that a caller
 * without the role is never told the tool exists.</p>
 */
@DisplayName("@EasyGuard wiring")
class EasyGuardWiringTest {

    interface Assistant {
        String ask(String question);
    }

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

    /** A guard that names no role at all — a mistake the build should refuse. */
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

    /** Asks for the guarded tool by name, whether or not it was offered one. */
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

    // --- the catalog, which is the half LangChain4j cannot do ---

    @Test
    @DisplayName("a caller without the role is not even offered the guarded tool")
    void guardedToolIsAbsentForACallerWithoutTheRole() {
        RecordingModel model = new RecordingModel();

        EasyAI.assistant(Assistant.class)
                .withChatModel(model)
                .withTools(new OrderService())
                .withRoles(role -> false)
                .build()
                .ask("reverse the invoice for ORD-004");

        assertThat(model.offeredTools).containsExactly("getOrder");
    }

    @Test
    @DisplayName("a caller with the role is offered both tools")
    void guardedToolIsOfferedToACallerWithTheRole() {
        RecordingModel model = new RecordingModel();

        EasyAI.assistant(Assistant.class)
                .withChatModel(model)
                .withTools(new OrderService())
                .withRoles("FINANCE_MANAGER"::equals)
                .build()
                .ask("reverse the invoice for ORD-004");

        assertThat(model.offeredTools).containsExactlyInAnyOrder("getOrder", "issueCreditNote");
    }

    @Test
    @DisplayName("with no role source at all the guarded tool is hidden, not offered")
    void noRoleSourceMeansHidden() {
        RecordingModel model = new RecordingModel();

        // No withRoles(...), and these tests run outside any container, so discovery finds nothing.
        EasyAI.assistant(Assistant.class)
                .withChatModel(model)
                .withTools(new OrderService())
                .build()
                .ask("reverse the invoice for ORD-004");

        assertThat(model.offeredTools).containsExactly("getOrder");
    }

    @Test
    @DisplayName("an assistant with no guarded tools behaves exactly as before")
    void unguardedToolsAreUnaffected() {
        RecordingModel model = new RecordingModel();

        EasyAI.assistant(Assistant.class)
                .withChatModel(model)
                .withTools(new OnlyOpenTools())
                .build()
                .ask("hello");

        assertThat(model.offeredTools).containsExactly("ping");
    }

    public static class OnlyOpenTools {
        @EasyTool("Answers.")
        public String ping() {
            return "pong";
        }
    }

    // --- the gate, which catches a name the model was never shown ---

    @Test
    @DisplayName("a tool call the caller may not make does not reach the method")
    void guardedMethodDoesNotRunForACallerWithoutTheRole() {
        OrderService tools = new OrderService();

        String answer = EasyAI.assistant(Assistant.class)
                .withChatModel(new ModelThatDemandsTheGuardedTool())
                .withTools(tools)
                .withRoles(role -> false)
                .build()
                .ask("reverse the invoice for ORD-004");

        assertThat(tools.creditNoteRan)
                .as("the guarded business method must not have been invoked")
                .isFalse();
        assertThat(answer).isEqualTo("done");
    }

    @Test
    @DisplayName("the same call runs normally for a caller who holds the role")
    void guardedMethodRunsForACallerWithTheRole() {
        OrderService tools = new OrderService();

        EasyAI.assistant(Assistant.class)
                .withChatModel(new ModelThatDemandsTheGuardedTool())
                .withTools(tools)
                .withRoles("FINANCE_MANAGER"::equals)
                .build()
                .ask("reverse the invoice for ORD-004");

        assertThat(tools.creditNoteRan).isTrue();
    }

    // --- the mistake that must not ship ---

    @Test
    @DisplayName("@EasyGuard with no roles fails the build and names the method")
    void emptyGuardFailsTheBuild() {
        assertThatThrownBy(() -> EasyAI.assistant(Assistant.class)
                .withChatModel(new RecordingModel())
                .withTools(new MisconfiguredService())
                .build())
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("declares no roles")
                .hasMessageContaining("sensitive");
    }
}
