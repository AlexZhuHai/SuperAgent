package com.superagent.agent.chat;

import com.superagent.agent.log.AgentLogService;
import com.superagent.api.chat.ChatSegmentDto;
import com.superagent.api.chat.MessageDto;
import com.superagent.core.agent.AgentStore;
import com.superagent.core.chat.AgentType;
import com.superagent.core.chat.ChatMessage;
import com.superagent.core.chat.ChatSession;
import com.superagent.core.chat.ChatStore;
import com.superagent.core.chat.MessageRole;
import com.superagent.core.chat.SessionStatus;
import com.superagent.platform.settings.SettingsService;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** A shared agent's members each go on in their own session: the conversation still reads in the order it was said. */
class AgentHistoryOrderTest {

    private static final Instant T = Instant.parse("2026-12-15T08:00:00Z");

    @Test
    void membersTakingTurnsReadInTheOrderTheySpokeNotSessionBySession() {
        ChatStore store = mock(ChatStore.class);
        ChatSession wang = session("s-wang", T);
        ChatSession chen = session("s-chen", T.plusSeconds(30));
        when(store.listSessionsByAgent("a1")).thenReturn(List.of(chen, wang));
        when(store.listMessages("s-wang")).thenReturn(List.of(
                said("w1", "s-wang", MessageRole.USER, 0), said("w1r", "s-wang", MessageRole.ASSISTANT, 10),
                said("w2", "s-wang", MessageRole.USER, 60), said("w2r", "s-wang", MessageRole.ASSISTANT, 70)));
        when(store.listMessages("s-chen")).thenReturn(List.of(
                said("c1", "s-chen", MessageRole.USER, 30), said("c1r", "s-chen", MessageRole.ASSISTANT, 40),
                said("c2", "s-chen", MessageRole.USER, 80), said("c2r", "s-chen", MessageRole.ASSISTANT, 90)));
        ChatService chat = chat(store);

        List<ChatSegmentDto> history = chat.agentHistory("a1");

        assertThat(history.stream().flatMap(s -> s.messages().stream()).map(MessageDto::id))
                .containsExactly("w1", "w1r", "c1", "c1r", "w2", "w2r", "c2", "c2r");
        assertThat(history).extracting(ChatSegmentDto::sessionId).containsExactly("s-wang", "s-chen", "s-wang", "s-chen");
        assertThat(chat.agentHistorySessions("a1")).containsExactly("s-wang", "s-chen");
    }

    private static ChatSession session(String id, Instant created) {
        return new ChatSession(id, "Ada", AgentType.CLAUDE, null, "/tmp/ws", "a1", SessionStatus.ACTIVE, created, created);
    }

    private static ChatMessage said(String id, String session, MessageRole role, int second) {
        return new ChatMessage(id, session, role, id, T.plusSeconds(second));
    }

    private static ChatService chat(ChatStore store) {
        return new ChatService(store, mock(AgentStore.class), mock(SettingsService.class), null,
                mock(com.superagent.runtime.attachment.ImageAttachmentStore.class), null, null, null,
                mock(AgentLogService.class), List.of(), mock(com.superagent.runtime.mcp.McpGrants.class), null,
                mock(com.superagent.core.user.UserStore.class),
                "/tmp/sa-history-order-" + UUID.randomUUID(), "", "Read", false, 1000, false, "");
    }
}
