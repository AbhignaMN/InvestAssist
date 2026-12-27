package com.investassist.controller;

import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.investassist.model.AskModels.AskResponse;
import com.investassist.service.AssistantService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(AskController.class)
class AskControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private AssistantService assistantService;

    @Test
    void returnsOkWithAssistantResponseForValidQuestion() throws Exception {
        when(assistantService.ask("Compare all opportunities"))
                .thenReturn(new AskResponse("Comparison summary...", "fallback", false));

        mockMvc.perform(post("/ask")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"question\":\"Compare all opportunities\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.answer").value("Comparison summary..."))
                .andExpect(jsonPath("$.mode").value("fallback"))
                .andExpect(jsonPath("$.guardrailTriggered").value(false));
    }

    @Test
    void returnsBadRequestForBlankQuestion() throws Exception {
        mockMvc.perform(post("/ask")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"question\":\"   \"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("Please enter a question."));
    }
}
