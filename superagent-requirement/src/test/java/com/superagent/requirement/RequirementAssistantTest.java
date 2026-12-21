package com.superagent.requirement;

import com.superagent.core.provider.ModelRouter;
import com.superagent.core.requirement.Requirement;
import com.superagent.core.requirement.RequirementOrigin;
import com.superagent.core.requirement.RequirementPriority;
import com.superagent.core.requirement.RequirementStatus;
import com.superagent.platform.provider.ModelCall;
import com.superagent.platform.settings.SettingsService;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Filling in a requirement runs on the company's model, or, for a company with none, on its writer's computer. */
class RequirementAssistantTest {

    private static final String ANSWER = "{\"description\": \"做完：登录页有验证码\", \"priority\": \"high\", \"tags\": [\"登录\"]}";

    private final Requirement r = new Requirement(null, "p1", "builtin", "R-1", "登录页加验证码", null, null,
            RequirementStatus.TODO, null, null, RequirementPriority.NORMAL, true, RequirementOrigin.MANUAL,
            "owner", "bob", null, List.of(), Instant.now(), Instant.now());

    @Test
    void withNoCompanyModelItIsFilledInOnTheWritersOwnComputer() {
        ModelCall call = mock(ModelCall.class);
        ModelRouter router = mock(ModelRouter.class);
        when(router.chatModels()).thenReturn(List.of());
        when(call.askOnTheirComputer(eq(List.of("bob", "owner")), anyString(), anyLong(), any())).thenReturn(ANSWER);
        RequirementAssistant assistant = new RequirementAssistant(call, mock(SettingsService.class));
        assistant.setRouter(router);

        RequirementAssistant.Refinement f = assistant.refine(r, List.of());

        assertThat(f.priority()).isEqualTo(RequirementPriority.HIGH);
        assertThat(f.tags()).containsExactly("登录");
        verify(call, never()).ask(any(), anyString(), anyLong(), any());
    }

    @Test
    void aCompanyModelIsUsedWhenThereIsOne() {
        ModelCall call = mock(ModelCall.class);
        ModelRouter router = mock(ModelRouter.class);
        when(router.chatModels()).thenReturn(List.of("opus"));
        when(router.cheapest()).thenReturn(java.util.Optional.of(new ModelRouter.ModelChoice("haiku", "claude")));
        when(call.ask(eq("haiku"), anyString(), anyLong(), any())).thenReturn(ANSWER);
        RequirementAssistant assistant = new RequirementAssistant(call, mock(SettingsService.class));
        assistant.setRouter(router);

        assertThat(assistant.refine(r, List.of()).description()).contains("验证码");
        verify(call, never()).askOnTheirComputer(any(), anyString(), anyLong(), any());
    }
}
