package com.oriole.platform.resource;

import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.boot.test.mock.mockito.MockBean;
import com.oriole.platform.identity.api.IdentityAuthorizationClient;
import com.oriole.platform.identity.api.IdentityModels.InternalAuthorizationResponse;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@org.springframework.test.context.ActiveProfiles("test")
class ResourceApplicationTest {

    @Autowired
    private TestRestTemplate restTemplate;

    @Autowired
    private org.springframework.jdbc.core.JdbcTemplate jdbc;

    @MockBean
    private IdentityAuthorizationClient identityClient;

    @Test
    void healthEndpointIsAvailableAfterApplicationStarts() {
        ResponseEntity<JsonNode> response =
                restTemplate.getForEntity("/actuator/health", JsonNode.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().path("status").asText()).isEqualTo("UP");
    }

    @Test
    void managesSpaceHierarchyAndSearchesStaticSeatsWithoutOwningBookingState() {
        org.mockito.BDDMockito.given(identityClient.authorize(org.mockito.ArgumentMatchers.anyString(),
                org.mockito.ArgumentMatchers.eq("resource:admin")))
                .willReturn(new InternalAuthorizationResponse(1L, "admin", java.util.Set.of("SYSTEM_ADMIN"),
                        java.util.Set.of("resource:admin"), true));
        org.springframework.http.HttpHeaders adminHeaders = new org.springframework.http.HttpHeaders();
        adminHeaders.setBearerAuth("test-admin-session");

        JsonNode campus = restTemplate.postForObject("/api/resources/campuses",
                new org.springframework.http.HttpEntity<>(java.util.Map.of("code", "FDU", "name", "复旦大学"), adminHeaders),
                JsonNode.class);
        long campusId = campus.path("data").path("id").asLong();
        JsonNode building = restTemplate.postForObject("/api/resources/campuses/" + campusId + "/buildings",
                new org.springframework.http.HttpEntity<>(java.util.Map.of("code", "ZIB", "name", "智华楼"), adminHeaders),
                JsonNode.class);
        long buildingId = building.path("data").path("id").asLong();
        JsonNode floor = restTemplate.postForObject("/api/resources/buildings/" + buildingId + "/floors",
                new org.springframework.http.HttpEntity<>(java.util.Map.of("code", "2F", "name", "二楼", "sortOrder", 2), adminHeaders),
                JsonNode.class);
        long floorId = floor.path("data").path("id").asLong();
        JsonNode room = restTemplate.postForObject("/api/resources/floors/" + floorId + "/rooms",
                new org.springframework.http.HttpEntity<>(java.util.Map.of("code", "201", "name", "自习室201", "roomType", "STUDY_ROOM"), adminHeaders),
                JsonNode.class);
        long roomId = room.path("data").path("id").asLong();
        JsonNode seat = restTemplate.postForObject("/api/resources/rooms/" + roomId + "/seats",
                new org.springframework.http.HttpEntity<>(java.util.Map.of("code", "A01", "name", "A01", "seatType", "STANDARD", "features", java.util.List.of("POWER")), adminHeaders),
                JsonNode.class);
        assertThat(seat.path("data").path("status").asText()).isEqualTo("ACTIVE");

        ResponseEntity<JsonNode> result = restTemplate.getForEntity(
                "/api/resources/seats/search?campusId=" + campusId + "&seatType=STANDARD&status=ACTIVE", JsonNode.class);
        assertThat(result.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(result.getBody().path("data").size()).isEqualTo(1);
        assertThat(result.getBody().path("data").get(0).path("code").asText()).isEqualTo("A01");
        String activeQuery = "/api/resources/seats/active?campusId=" + campusId
                + "&seatId=" + seat.path("data").path("id").asLong() + "&afterId=0&limit=1";
        assertThat(restTemplate.getForObject(activeQuery, JsonNode.class).at("/data/0/code").asText()).isEqualTo("A01");
        jdbc.update("UPDATE resource_rooms SET status = 'INACTIVE' WHERE id = ?", roomId);
        assertThat(restTemplate.getForObject(activeQuery, JsonNode.class).path("data").size()).isZero();

        org.mockito.BDDMockito.then(identityClient).should(org.mockito.Mockito.times(5))
                .authorize(org.mockito.ArgumentMatchers.anyString(), org.mockito.ArgumentMatchers.eq("resource:admin"));
    }
}
