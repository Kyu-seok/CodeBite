package com.codebite.problem;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** {@code ProblemDetail.hasRecallSet}, against the committed {@code recall-sets/} files: {@code snack-drawer-pair} has one, {@code rotting-donuts} none. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class RecallSetDetailTest {

    @Autowired
    private MockMvc mockMvc;

    @Test
    void theDetailSaysAProblemHasARecallSet() throws Exception {
        mockMvc.perform(get("/api/problems/snack-drawer-pair"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.hasRecallSet").value(true));
    }

    @Test
    void theDetailSaysAProblemHasNoRecallSet() throws Exception {
        mockMvc.perform(get("/api/problems/rotting-donuts"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.hasRecallSet").value(false));
    }
}
