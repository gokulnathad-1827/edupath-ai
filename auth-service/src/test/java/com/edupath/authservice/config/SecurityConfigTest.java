package com.edupath.authservice.config;

import com.edupath.authservice.controller.AuthController;
import com.edupath.authservice.dto.LoginResponse;
import com.edupath.authservice.dto.UserResponse;
import com.edupath.authservice.security.CustomUserDetailsService;
import com.edupath.authservice.security.JwtAuthenticationFilter;
import com.edupath.authservice.security.JwtService;
import com.edupath.authservice.service.AuthService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(controllers = AuthController.class)
@Import({SecurityConfig.class, CorsConfig.class, JwtAuthenticationFilter.class})
class SecurityConfigTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private AuthService authService;

    @MockitoBean
    private JwtService jwtService;

    @MockitoBean
    private CustomUserDetailsService userDetailsService;

    @Test
    void me_withoutAuth_returns401() throws Exception {
        mockMvc.perform(get("/auth/me"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @WithMockUser(username = "admin@example.com", roles = "ADMIN")
    void me_withAuth_returns200() throws Exception {
        when(authService.getCurrentUser()).thenReturn(
                UserResponse.builder().id("1").email("admin@example.com").role("ROLE_ADMIN").build()
        );

        mockMvc.perform(get("/auth/me"))
                .andExpect(status().isOk());
    }

    @Test
    void changePassword_withoutAuth_returns401() throws Exception {
        mockMvc.perform(post("/auth/change-password")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"oldPassword\":\"oldPass1\",\"newPassword\":\"newPass1\"}"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @WithMockUser(username = "student@example.com", roles = "STUDENT")
    void changePassword_withShortNewPassword_returns400() throws Exception {
        mockMvc.perform(post("/auth/change-password")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"oldPassword\":\"oldPass1\",\"newPassword\":\"123\"}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void login_remainsAccessibleWithoutAuth() throws Exception {
        when(authService.login(any())).thenReturn(
                LoginResponse.builder().token("t").type("Bearer").email("admin@example.com").role("ROLE_ADMIN").build()
        );

        mockMvc.perform(post("/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"admin@example.com\",\"password\":\"pass123\"}"))
                .andExpect(status().isOk());
    }
}
