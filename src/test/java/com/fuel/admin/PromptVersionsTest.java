package com.fuel.admin;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import com.fuel.admin.settings.LlmAdminClient;

/** Leer, crear y activar versiones de prompt: el panel solo se lo pide a fuel-llm. */
@IntegrationTest
class PromptVersionsTest {

    @Autowired MockMvc mvc;
    @MockitoBean LlmAdminClient llm;

    @Test
    void necesitaSesion() throws Exception {
        mvc.perform(get("/api/v1/prompts/chat/versions")).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/v1/prompts/chat/versions/2/activate")).andExpect(status().isUnauthorized());
    }

    @Test
    void leeLasVersionesConSuTexto() throws Exception {
        when(llm.promptVersions("chat")).thenReturn(List.of(Map.of("version", 2, "active", true, "systemPrompt", "Eres el coach")));
        mvc.perform(get("/api/v1/prompts/chat/versions").with(jwt())).andExpect(status().isOk())
                .andExpect(jsonPath("$[0].version").value(2)).andExpect(jsonPath("$[0].systemPrompt").value("Eres el coach"));
    }

    @Test
    @SuppressWarnings("unchecked")
    void creaUnaVersionNuevaYLaActiva() throws Exception {
        when(llm.newPrompt(eq("chat"), any())).thenReturn(Map.of("version", 3, "active", true));
        mvc.perform(post("/api/v1/prompts/chat/versions").with(jwt()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"systemPrompt\":\"Eres el coach\",\"userTemplate\":\"{{mensaje}}\",\"variables\":[\"mensaje\"],\"note\":\"Más corto\",\"activate\":true}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.version").value(3));
        ArgumentCaptor<Map<String, Object>> sent = ArgumentCaptor.forClass(Map.class);
        verify(llm).newPrompt(eq("chat"), sent.capture());
        assertThat(sent.getValue()).containsEntry("note", "Más corto").containsEntry("activate", true).containsEntry("variables", List.of("mensaje"));
    }

    @Test
    void sinTextoNoSeCreaYSeActivaUnaVersionAnterior() throws Exception {
        mvc.perform(post("/api/v1/prompts/chat/versions").with(jwt()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"systemPrompt\":\"\",\"userTemplate\":\"x\"}")).andExpect(status().isBadRequest());
        verify(llm, never()).newPrompt(any(), any());
        when(llm.activatePrompt("chat", 1)).thenReturn(Map.of("version", 1, "active", true));
        mvc.perform(post("/api/v1/prompts/chat/versions/1/activate").with(jwt())).andExpect(status().isOk())
                .andExpect(jsonPath("$.active").value(true));
    }
}
