package com.syncmate;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.syncmate.auth.google.GoogleOAuthClient;
import com.syncmate.auth.google.GoogleUserInfo;
import com.syncmate.user.AuthProvider;
import com.syncmate.user.User;
import com.syncmate.user.UserRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureMockMvc
@ActiveProfiles("test")
class GoogleOAuthAndHistoryIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @MockBean
    private GoogleOAuthClient googleOAuthClient;

    @Test
    void googleOAuthActsAsBothRegisterAndLoginAndLinksVerifiedEmail() throws Exception {
        when(googleOAuthClient.isConfigured()).thenReturn(true);
        when(googleOAuthClient.isWebCodeFlowEnabled()).thenReturn(true);
        when(googleOAuthClient.isDesktopCodeFlowEnabled()).thenReturn(true);
        when(googleOAuthClient.getPrimaryClientId()).thenReturn("test-google-client.apps.googleusercontent.com");
        when(googleOAuthClient.getClientIdForPlatform("web")).thenReturn("test-google-client.apps.googleusercontent.com");
        when(googleOAuthClient.getClientIdForPlatform("mobile")).thenReturn("test-google-client.apps.googleusercontent.com");
        when(googleOAuthClient.getClientIdForPlatform("desktop")).thenReturn("test-desktop-client.apps.googleusercontent.com");

        mockMvc.perform(get("/api/v1/auth/google/config"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.enabled").value(true))
                .andExpect(jsonPath("$.hasWebCodeFlow").value(true))
                .andExpect(jsonPath("$.hasDesktopCodeFlow").value(true));

        String redirectUri = "http://127.0.0.1:8081/oauth/google/callback";
        MvcResult urlRes = mockMvc.perform(get("/api/v1/auth/google/url").param("redirectUri", redirectUri))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.authUrl").isNotEmpty())
                .andExpect(jsonPath("$.state").isNotEmpty())
                .andReturn();
        String state = objectMapper.readTree(urlRes.getResponse().getContentAsString()).get("state").asText();

        GoogleUserInfo firstUser = new GoogleUserInfo("sub-alice-001", "Alice.Runner@gmail.com", true, "Alice Runner");
        when(googleOAuthClient.exchangeCodeAndVerify(eq("auth-code-1"), eq(redirectUri), eq("web"))).thenReturn(firstUser);

        // 1. First Google login -> auto-registers
        MvcResult regRes = mockMvc.perform(post("/api/v1/auth/google/code")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "code", "auth-code-1",
                                "redirectUri", redirectUri,
                                "state", state
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.accessToken").isNotEmpty())
                .andExpect(jsonPath("$.username").value("alice_runner"))
                .andReturn();
        JsonNode regJson = objectMapper.readTree(regRes.getResponse().getContentAsString());
        long aliceId = regJson.get("userId").asLong();
        String aliceToken = regJson.get("accessToken").asText();

        mockMvc.perform(get("/api/v1/users/me")
                        .header("Authorization", "Bearer " + aliceToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.email").value("alice.runner@gmail.com"))
                .andExpect(jsonPath("$.authProvider").value("GOOGLE"))
                .andExpect(jsonPath("$.displayName").value("Alice Runner"));

        // 2. Local password login must be rejected cleanly for GOOGLE-only account
        mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "username", "alice_runner",
                                "password", "anything123"
                        ))))
                .andExpect(status().isUnauthorized());

        // 3. Second Google login with same sub -> returns same userId
        when(googleOAuthClient.verifyIdToken("id-token-alice")).thenReturn(firstUser);
        mockMvc.perform(post("/api/v1/auth/google")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("idToken", "id-token-alice"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.userId").value(aliceId))
                .andExpect(jsonPath("$.username").value("alice_runner"));

        // 4. Tampered OAuth state must be rejected
        mockMvc.perform(post("/api/v1/auth/google/code")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "code", "auth-code-1",
                                "redirectUri", redirectUri,
                                "state", state + "tampered"
                        ))))
                .andExpect(status().isUnauthorized());

        // 5. Existing local user with matching email links seamlessly and transitions to BOTH
        User bob = new User("bob_local", passwordEncoder.encode("secret123"));
        bob.setEmail("bob.runner@gmail.com");
        bob = userRepository.save(bob);
        when(googleOAuthClient.verifyIdToken("id-token-bob"))
                .thenReturn(new GoogleUserInfo("sub-bob-999", "bob.runner@gmail.com", true, "Bob"));
        mockMvc.perform(post("/api/v1/auth/google")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("idToken", "id-token-bob"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.userId").value(bob.getId()))
                .andExpect(jsonPath("$.username").value("bob_local"));
        assertEquals(AuthProvider.BOTH, userRepository.findById(bob.getId()).orElseThrow().getAuthProvider());

        // 6. Desktop platform flow uses desktop client & exchanges code with platform=desktop
        String desktopRedirect = "http://127.0.0.1:54321/callback";
        MvcResult deskUrlRes = mockMvc.perform(get("/api/v1/auth/google/url")
                        .param("redirectUri", desktopRedirect)
                        .param("platform", "desktop"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.authUrl").isNotEmpty())
                .andReturn();
        String deskState = objectMapper.readTree(deskUrlRes.getResponse().getContentAsString()).get("state").asText();
        when(googleOAuthClient.exchangeCodeAndVerify(eq("desk-code-1"), eq(desktopRedirect), eq("desktop"))).thenReturn(firstUser);
        mockMvc.perform(post("/api/v1/auth/google/code")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "code", "desk-code-1",
                                "redirectUri", desktopRedirect,
                                "state", deskState
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.userId").value(aliceId));
    }

    @Test
    void historyReturnsCompletedWorkoutsTracksAndEnforcesAccessControl() throws Exception {
        String runnerToken = registerAndGetToken("hist_runner", "pass1234");
        String outsiderToken = registerAndGetToken("hist_outsider", "pass1234");

        // Create room -> start -> ingest points -> finish
        MvcResult createRes = mockMvc.perform(post("/api/v1/rooms")
                        .header("Authorization", "Bearer " + runnerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "title", "Вечерний забег",
                                "roomMode", "MARATHON",
                                "goalType", "DISTANCE_METERS",
                                "goalValue", 5000,
                                "isPublic", false
                        ))))
                .andExpect(status().isCreated())
                .andReturn();
        long roomId = objectMapper.readTree(createRes.getResponse().getContentAsString()).get("id").asLong();

        mockMvc.perform(post("/api/v1/rooms/" + roomId + "/start")
                        .header("Authorization", "Bearer " + runnerToken))
                .andExpect(status().isOk());

        long t0 = System.currentTimeMillis() - 10_000L;
        mockMvc.perform(post("/api/v1/rooms/" + roomId + "/telemetry")
                        .header("Authorization", "Bearer " + runnerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "schemaVersion", 2,
                                "points", List.of(
                                        Map.of("lat", 53.9000, "lon", 27.5600, "timestampMs", t0, "speedMps", 3.2, "steps", 0, "altitudeM", 210.0),
                                        Map.of("lat", 53.9001, "lon", 27.5601, "timestampMs", t0 + 5000, "speedMps", 3.0, "steps", 12, "altitudeM", 211.0)
                                )
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.acceptedCount").value(2));

        mockMvc.perform(post("/api/v1/rooms/" + roomId + "/finish")
                        .header("Authorization", "Bearer " + runnerToken))
                .andExpect(status().isOk());

        // List history
        mockMvc.perform(get("/api/v1/history")
                        .header("Authorization", "Bearer " + runnerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].roomId").value(roomId))
                .andExpect(jsonPath("$.content[0].title").value("Вечерний забег"))
                .andExpect(jsonPath("$.content[0].roomMode").value("MARATHON"))
                .andExpect(jsonPath("$.content[0].myRank").value(1))
                .andExpect(jsonPath("$.totals.totalWorkouts").value(1));

        // Detail & track
        mockMvc.perform(get("/api/v1/history/" + roomId)
                        .header("Authorization", "Bearer " + runnerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.summary.roomId").value(roomId))
                .andExpect(jsonPath("$.participants[0].username").value("hist_runner"))
                .andExpect(jsonPath("$.myTrack.length()").value(2));

        mockMvc.perform(get("/api/v1/history/" + roomId + "/track")
                        .header("Authorization", "Bearer " + runnerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2));

        // Outsider access denied
        mockMvc.perform(get("/api/v1/history/" + roomId)
                        .header("Authorization", "Bearer " + outsiderToken))
                .andExpect(status().isForbidden());
    }

    private String registerAndGetToken(String username, String password) throws Exception {
        MvcResult res = mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "username", username,
                                "password", password
                        ))))
                .andExpect(status().isCreated())
                .andReturn();
        return objectMapper.readTree(res.getResponse().getContentAsString()).get("accessToken").asText();
    }
}
