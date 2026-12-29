package com.oriole.platform;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.Map;
import java.util.stream.StreamSupport;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.ResponseEntity;
import org.springframework.test.annotation.DirtiesContext;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@DirtiesContext
abstract class PlatformApiTest extends IsolatedDatabaseTest {
    static final String IDENTITY = "/api/identity";
    static final String RESOURCES = "/api/resources";
    static final String SUPPORT = "/api/support";
    static final String PASSWORD = "IntegrationPassword123!";

    @Autowired TestRestTemplate http;

    record Session(long id, String token) {}
    record Space(long campus, long building, long floor, long room, long seat) {}

    Session bootstrap() {
        var headers = new HttpHeaders();
        headers.set("X-Bootstrap-Token", "test-bootstrap-token");
        var response = http.postForEntity(IDENTITY + "/bootstrap", new HttpEntity<>(headers), JsonNode.class);
        assertThat(response.getBody().path("code").asInt()).isEqualTo(200);
        return login("test-admin", "TestAdminPassword123!");
    }

    Session login(String username, String password) {
        var login = post(null, IDENTITY + "/login", Map.of("username", username, "password", password));
        return new Session(login.at("/user/id").asLong(), login.path("accessToken").asText());
    }

    Session account(Session admin, String user, String... permissions) {
        long id = post(admin, IDENTITY + "/users",
                Map.of("username", user, "displayName", user, "password", PASSWORD)).path("id").asLong();
        if (permissions.length > 0) {
            long role = post(admin, IDENTITY + "/roles",
                    Map.of("code", "role_" + user, "name", user)).path("id").asLong();
            var registry = get(admin, IDENTITY + "/permissions");
            for (String code : permissions) {
                long permission = StreamSupport.stream(registry.spliterator(), false)
                        .filter(p -> code.equals(p.path("code").asText())).findFirst()
                        .orElseThrow(() -> new AssertionError("Missing permission " + code)).get("id").asLong();
                post(admin, IDENTITY + "/roles/" + role + "/permissions/" + permission, null);
            }
            post(admin, IDENTITY + "/users/" + id + "/roles/" + role, null);
        }
        return login(user, PASSWORD);
    }

    Space space(Session admin) {
        var name = Map.of("code", "A", "name", "测试");
        long campus = post(admin, RESOURCES + "/campuses", name).get("id").asLong();
        long building = post(admin, RESOURCES + "/campuses/" + campus + "/buildings", name).get("id").asLong();
        long floor = post(admin, RESOURCES + "/buildings/" + building + "/floors", name).get("id").asLong();
        long room = post(admin, RESOURCES + "/floors/" + floor + "/rooms",
                Map.of("code", "101", "name", "自习室", "roomType", "CLASSROOM")).get("id").asLong();
        long seat = post(admin, RESOURCES + "/rooms/" + room + "/seats",
                Map.of("code", "01", "name", "座位", "seatType", "NORMAL", "features", new String[]{"POWER"}))
                .get("id").asLong();
        return new Space(campus, building, floor, room, seat);
    }

    ResponseEntity<JsonNode> request(Session actor, HttpMethod method, String path, Object body) {
        var headers = new HttpHeaders();
        if (actor != null) {
            headers.setBearerAuth(actor.token());
        }
        return http.exchange(path, method, new HttpEntity<>(body, headers), JsonNode.class);
    }

    JsonNode ok(Session actor, HttpMethod method, String path, Object body) {
        var response = request(actor, method, path, body);
        assertThat(response.getStatusCode().value()).as("%s %s", method, path).isEqualTo(200);
        var result = response.getBody();
        assertThat(result.path("code").asInt()).as("%s %s %s", method, path, result.path("msg")).isEqualTo(200);
        return result.path("data");
    }

    JsonNode get(Session actor, String path) {
        return ok(actor, HttpMethod.GET, path, null);
    }

    JsonNode post(Session actor, String path, Object body) {
        return ok(actor, HttpMethod.POST, path, body);
    }
}
