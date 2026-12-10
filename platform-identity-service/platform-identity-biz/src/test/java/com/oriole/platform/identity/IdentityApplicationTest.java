package com.oriole.platform.identity;

import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@org.springframework.test.context.ActiveProfiles("test")
class IdentityApplicationTest {

    @Autowired
    private TestRestTemplate restTemplate;

    @Test
    void healthEndpointIsAvailableAfterApplicationStarts() {
        ResponseEntity<JsonNode> response =
                restTemplate.getForEntity("/actuator/health", JsonNode.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().path("status").asText()).isEqualTo("UP");
    }

    @Test
    void bootstrapCreatesAdminAndRbacAndRejectsRepeatedBootstrap() {
        org.springframework.http.HttpHeaders headers = new org.springframework.http.HttpHeaders();
        headers.set("X-Bootstrap-Token", "test-bootstrap-token");
        ResponseEntity<JsonNode> created = restTemplate.exchange("/api/identity/bootstrap",
                org.springframework.http.HttpMethod.POST,
                new org.springframework.http.HttpEntity<>(headers), JsonNode.class);

        assertThat(created.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(created.getBody().path("data").path("username").asText()).isEqualTo("test-admin");
        assertThat(created.getBody().path("data").path("roles").get(0).asText()).isEqualTo("SYSTEM_ADMIN");

        ResponseEntity<JsonNode> repeated = restTemplate.exchange("/api/identity/bootstrap",
                org.springframework.http.HttpMethod.POST,
                new org.springframework.http.HttpEntity<>(headers), JsonNode.class);
        assertThat(repeated.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(repeated.getBody().path("code").asInt()).isEqualTo(2111);
    }

    @Test
    void adminCanLoginAndCreateUserAndNonAdminCannotManageUsers() {
        org.springframework.http.HttpHeaders bootstrapHeaders = new org.springframework.http.HttpHeaders();
        bootstrapHeaders.set("X-Bootstrap-Token", "test-bootstrap-token");
        restTemplate.exchange("/api/identity/bootstrap", org.springframework.http.HttpMethod.POST,
                new org.springframework.http.HttpEntity<>(bootstrapHeaders), JsonNode.class);

        ResponseEntity<JsonNode> login = restTemplate.postForEntity("/api/identity/login",
                java.util.Map.of("username", "test-admin", "password", "TestAdminPassword123!"), JsonNode.class);
        assertThat(login.getStatusCode()).isEqualTo(HttpStatus.OK);
        String adminToken = login.getBody().path("data").path("accessToken").asText();

        org.springframework.http.HttpHeaders adminHeaders = new org.springframework.http.HttpHeaders();
        adminHeaders.setBearerAuth(adminToken);
        ResponseEntity<JsonNode> user = restTemplate.exchange("/api/identity/users",
                org.springframework.http.HttpMethod.POST,
                new org.springframework.http.HttpEntity<>(java.util.Map.of(
                        "username", "student-1", "password", "StudentPassword123!",
                        "displayName", "测试学生", "email", "student@example.edu"), adminHeaders), JsonNode.class);
        assertThat(user.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(user.getBody().path("data").path("username").asText()).isEqualTo("student-1");

        ResponseEntity<JsonNode> studentLogin = restTemplate.postForEntity("/api/identity/login",
                java.util.Map.of("username", "student-1", "password", "StudentPassword123!"), JsonNode.class);
        String studentToken = studentLogin.getBody().path("data").path("accessToken").asText();
        org.springframework.http.HttpHeaders studentHeaders = new org.springframework.http.HttpHeaders();
        studentHeaders.setBearerAuth(studentToken);
        ResponseEntity<JsonNode> forbidden = restTemplate.exchange("/api/identity/users",
                org.springframework.http.HttpMethod.GET,
                new org.springframework.http.HttpEntity<>(studentHeaders), JsonNode.class);
        assertThat(forbidden.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
        assertThat(forbidden.getBody().path("code").asInt()).isEqualTo(1231);
    }

    @Test
    void internalPermissionCheckRequiresConfiguredToken() {
        org.springframework.http.HttpHeaders headers = new org.springframework.http.HttpHeaders();
        headers.set("X-Identity-Internal-Token", "test-internal-token");
        ResponseEntity<JsonNode> response = restTemplate.exchange("/api/identity/permissions/check",
                org.springframework.http.HttpMethod.POST,
                new org.springframework.http.HttpEntity<>(java.util.Map.of("userId", 1, "permission", "resource:admin"), headers),
                JsonNode.class);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody().path("code").asInt()).isEqualTo(2214);
    }
}
