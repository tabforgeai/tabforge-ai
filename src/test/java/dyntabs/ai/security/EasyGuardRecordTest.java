package dyntabs.ai.security;

import static org.assertj.core.api.Assertions.assertThat;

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
import dyntabs.ai.event.EasyAIEvent;
import dyntabs.ai.event.EasyAIEvent.Phase;
import dyntabs.ai.event.EasyAIEvent.Status;

/**
 * What the event stream records when a guarded tool is used or refused.
 *
 * <p>`@EasyGuard` answers <em>who may</em>. These tests cover the other half an application needs
 * before it can answer an auditor: <em>who did</em>. The record rides on the same event stream the
 * rest of the library narrates with, so an application that already listens gets it for free.</p>
 */
@DisplayName("@EasyGuard — the record of what happened")
class EasyGuardRecordTest {

    interface Assistant {
        String ask(String question);
    }

    /** One open tool and one guarded, as a business bean would have them. */
    public static class OrderService {

        @EasyTool("Returns the order with the given id.")
        public String getOrder(String orderId) {
            return "order " + orderId;
        }

        @EasyTool("Issues a credit note that reverses an invoice.")
        @EasyGuard(roles = "FINANCE_MANAGER")
        public String issueCreditNote(String orderId) {
            return "reversed " + orderId;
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

    /** Calls only the open tool. */
    static final class ModelThatCallsTheOpenTool implements ChatModel {

        private int turn = 0;

        @Override
        public ChatResponse doChat(ChatRequest request) {
            if (turn++ == 0) {
                ToolExecutionRequest call = ToolExecutionRequest.builder()
                        .id("1").name("getOrder").arguments("{\"orderId\":\"ORD-004\"}").build();
                return ChatResponse.builder().aiMessage(AiMessage.from(List.of(call))).build();
            }
            return ChatResponse.builder().aiMessage(AiMessage.from("done")).build();
        }
    }

    /** A role source that knows both the roles and the identity, as a container's does. */
    private static EasyGuardRoles signedInAs(String name, String role) {
        return new EasyGuardRoles() {
            @Override
            public boolean callerHasRole(String r) {
                return r.equals(role);
            }

            @Override
            public String callerName() {
                return name;
            }
        };
    }

    private static List<EasyAIEvent> guardEventsOf(List<EasyAIEvent> all) {
        return all.stream().filter(e -> e.phase() == Phase.GUARD).toList();
    }

    @Test
    @DisplayName("using a guarded tool records who used it")
    void allowedCallIsRecordedWithTheCaller() {
        List<EasyAIEvent> events = new ArrayList<>();

        EasyAI.assistant(Assistant.class)
                .withChatModel(new ModelThatDemandsTheGuardedTool())
                .withTools(new OrderService())
                .withRoles(signedInAs("ana.k", "FINANCE_MANAGER"))
                .withEventListener(events::add)
                .build()
                .ask("reverse the invoice for ORD-004");

        List<EasyAIEvent> guards = guardEventsOf(events);
        assertThat(guards).hasSize(1);
        assertThat(guards.get(0).status()).isEqualTo(Status.SUCCESS);
        assertThat(guards.get(0).toolName()).isEqualTo("issueCreditNote");
        assertThat(guards.get(0).caller()).isEqualTo("ana.k");
        assertThat(guards.get(0).detail()).contains("FINANCE_MANAGER");
        assertThat(guards.get(0).timestamp()).isNotNull();
    }

    @Test
    @DisplayName("a refused call is recorded too, with the caller who was refused")
    void refusedCallIsRecorded() {
        List<EasyAIEvent> events = new ArrayList<>();

        EasyAI.assistant(Assistant.class)
                .withChatModel(new ModelThatDemandsTheGuardedTool())
                .withTools(new OrderService())
                .withRoles(signedInAs("marko.p", "AGENT"))
                .withEventListener(events::add)
                .build()
                .ask("reverse the invoice for ORD-004");

        List<EasyAIEvent> guards = guardEventsOf(events);
        assertThat(guards).hasSize(1);
        assertThat(guards.get(0).status()).isEqualTo(Status.ERROR);
        assertThat(guards.get(0).caller()).isEqualTo("marko.p");
        assertThat(guards.get(0).toolName()).isEqualTo("issueCreditNote");
    }

    @Test
    @DisplayName("an unguarded tool produces no guard record at all")
    void openToolIsNotRecorded() {
        List<EasyAIEvent> events = new ArrayList<>();

        EasyAI.assistant(Assistant.class)
                .withChatModel(new ModelThatCallsTheOpenTool())
                .withTools(new OrderService())
                .withRoles(signedInAs("ana.k", "FINANCE_MANAGER"))
                .withEventListener(events::add)
                .build()
                .ask("what is the status of ORD-004");

        assertThat(guardEventsOf(events)).isEmpty();
    }

    @Test
    @DisplayName("a role source that does not reveal an identity still gates, and records null")
    void lambdaRoleSourceStillGates() {
        List<EasyAIEvent> events = new ArrayList<>();

        EasyAI.assistant(Assistant.class)
                .withChatModel(new ModelThatDemandsTheGuardedTool())
                .withTools(new OrderService())
                .withRoles(role -> role.equals("FINANCE_MANAGER"))   // a plain lambda: no name
                .withEventListener(events::add)
                .build()
                .ask("reverse the invoice for ORD-004");

        List<EasyAIEvent> guards = guardEventsOf(events);
        assertThat(guards).hasSize(1);
        assertThat(guards.get(0).status()).isEqualTo(Status.SUCCESS);
        assertThat(guards.get(0).caller())
                .as("authorization never needed the identity; only the record does")
                .isNull();
    }
}
