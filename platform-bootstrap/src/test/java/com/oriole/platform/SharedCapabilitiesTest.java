package com.oriole.platform;

import com.oriole.platform.audit.api.AuditModels.AuditEventRequest;
import com.oriole.platform.notification.api.NotificationModels.NotificationRequest;
import com.oriole.platform.notification.api.NotificationModels.Publication;
import com.oriole.platform.notification.api.NotificationPublisher;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Map;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpMethod;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.jdbc.core.JdbcTemplate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class SharedCapabilitiesTest extends PlatformApiTest {

    @Autowired JdbcTemplate db;
    @Autowired NotificationPublisher notifications;
    private Session admin;

    @BeforeAll
    void init() {
        http.getRestTemplate().setRequestFactory(new JdkClientHttpRequestFactory());
        admin = bootstrap();
    }

    @Test
    void roomScopeIsEnforcedForSearchAndDirectReservationEvenAfterMembershipRemoval() {
        var student = account(admin, "member");
        var space = space(admin);
        var organizations = IDENTITY + "/organizations";
        assertThat(request(student, HttpMethod.POST, organizations, Map.of("code", "A", "name", "学院"))
                .getStatusCode().value()).isEqualTo(403);
        var school = post(admin, organizations, Map.of("code", "A", "name", "学院"));
        var department = post(admin, organizations,
                Map.of("code", "CS", "name", "计算机系", "parentId", school.get("id").asLong()));
        long orgId = department.get("id").asLong();
        assertThat(get(admin, organizations).at("/1/parentId").asLong()).isEqualTo(school.get("id").asLong());
        assertThat(request(admin, HttpMethod.POST, organizations, Map.of("code", "CS", "name", "重复"))
                .getBody().path("code").asInt()).isEqualTo(2511);
        assertThat(request(admin, HttpMethod.POST, organizations, Map.of("code", "X", "name", "无上级", "parentId", 99999))
                .getBody().path("code").asInt()).isEqualTo(2512);
        String room = RESOURCES + "/rooms/" + space.room();
        var scope = Map.of("organizationId", orgId);
        assertThat(request(student, HttpMethod.PUT, room + "/organization", scope)
                .getStatusCode().value()).isEqualTo(403);
        ok(admin, HttpMethod.PUT, room + "/organization", scope);
        assertThat(get(null, room).get("organizationId").asLong()).isEqualTo(orgId);

        var start = LocalDateTime.now(ZoneId.of("Asia/Shanghai")).plusDays(2).withNano(0);
        var end = start.plusHours(1);
        var reservation = Map.of("campusId", space.campus(), "seatId", space.seat(), "startsAt", start, "endsAt", end);
        String search = "/api/seat/search?campusId=" + space.campus() + "&startsAt=" + start + "&endsAt=" + end;
        assertThat(get(null, search).get("seats")).isEmpty();
        assertThat(get(student, search).get("seats")).isEmpty();
        assertThat(request(student, HttpMethod.POST, "/api/seat/reservations", reservation)
                .getBody().get("code").asInt()).isEqualTo(7112);

        String membership = IDENTITY + "/users/" + student.id() + "/organizations/" + orgId;
        post(admin, membership, null);
        post(admin, membership, null);
        assertThat(get(student, IDENTITY + "/me/organizations")).hasSize(1);
        assertThat(get(student, search).at("/seats/0/id").asLong()).isEqualTo(space.seat());
        String active = RESOURCES + "/seats/active?campusId=" + space.campus() + "&afterId=0&limit=50";
        assertThat(get(null, active + "&userId=" + student.id())).isEmpty();
        assertThat(get(student, active + "&feature=POW")).isEmpty();
        assertThat(get(student, active + "&feature=POWER")).hasSize(1);
        ok(admin, HttpMethod.DELETE, membership, null);
        assertThat(get(student, IDENTITY + "/me/organizations")).isEmpty();
        assertThat(request(student, HttpMethod.POST, "/api/seat/reservations", reservation)
                .getBody().get("code").asInt()).isEqualTo(7112);
        ok(admin, HttpMethod.DELETE, room + "/organization", null);
        assertThat(get(null, search).at("/seats/0/id").asLong()).isEqualTo(space.seat());
    }

    @Test
    void technicianDirectoryRequiresDispatchAndExplicitActiveOperatorGrants() {
        var dispatcher = account(admin, "dispatcher", "maintenance:dispatch");
        var worker = account(admin, "operator", "maintenance:operate");
        String options = IDENTITY + "/maintenance-technicians";
        assertThat(request(worker, HttpMethod.GET, options, null).getStatusCode().value()).isEqualTo(403);
        var technicians = get(dispatcher, options);
        assertThat(technicians).hasSize(1);
        assertThat(technicians.get(0).size()).isEqualTo(2);
        assertThat(technicians.at("/0/id").asLong()).isEqualTo(worker.id());
        assertThat(technicians.at("/0/displayName").asText()).isEqualTo("operator");
        assertThat(get(dispatcher, options + "?afterId=" + worker.id())).isEmpty();
        assertThat(request(dispatcher, HttpMethod.GET, options + "?afterId=-1", null)
                .getBody().get("code").asInt()).isEqualTo(1111);
        ok(admin, HttpMethod.PATCH, IDENTITY + "/users/" + worker.id(),
                Map.of("displayName", "operator", "status", "DISABLED"));
        assertThat(get(dispatcher, options)).isEmpty();
        assertThat(request(worker, HttpMethod.GET, IDENTITY + "/me", null)
                .getBody().get("code").asInt()).isEqualTo(2122);
    }

    @Test
    void authorizationAndInboxOwnershipAreCheckedWithRealSessions() {
        var student = account(admin, "recipient", "support:notification:read");
        var other = account(admin, "other", "support:notification:read");
        assertThat(request(student, HttpMethod.POST, RESOURCES + "/campuses", Map.of("code", "X", "name", "X"))
                .getStatusCode().value()).isEqualTo(403);
        var notice = notifications.sendNotification(new NotificationRequest(student.id(), "提醒", "预约即将开始", "IN_APP"));
        String path = SUPPORT + "/users/" + student.id() + "/notifications";
        assertThat(request(other, HttpMethod.GET, path, null).getBody().get("code").asInt()).isEqualTo(6112);
        assertThat(request(other, HttpMethod.POST, path + "/" + notice.id() + "/read", null)
                .getBody().get("code").asInt()).isEqualTo(6112);
        assertThat(get(student, path).at("/0/status").asText()).isEqualTo("UNREAD");
        assertThat(post(student, path + "/" + notice.id() + "/read", null).get("status").asText()).isEqualTo("READ");
        assertThat(request(student, HttpMethod.GET, SUPPORT + "/audit-events", null).getStatusCode().value())
                .isEqualTo(403);
    }

    @Test
    void auditFailureRollsBackBothTheInboxAndTheIdempotencyKey() {
        String id = "rollback-test";
        var publication = new Publication(new NotificationRequest(admin.id(), "回滚测试", "事务测试", "IN_APP"),
                new AuditEventRequest(id, admin.id(), null, "TEST", "ROLLBACK_TEST", "TEST", "1", "SUCCESS",
                        Map.of(), LocalDateTime.now()));
        db.execute("ALTER TABLE support_audit_events ADD CONSTRAINT reject_test CHECK (action_code <> 'ROLLBACK_TEST')");
        try {
            assertThatThrownBy(() -> notifications.publish(publication)).isInstanceOf(DataIntegrityViolationException.class);
            assertThat(db.queryForObject("SELECT COUNT(*) FROM support_notifications WHERE title='回滚测试'",
                    Long.class)).isZero();
            assertThat(db.queryForObject("SELECT COUNT(*) FROM support_publications WHERE request_id=?", Long.class, id))
                    .isZero();
        } finally {
            db.execute("ALTER TABLE support_audit_events DROP CONSTRAINT reject_test");
        }
        assertThat(notifications.publish(publication)).isEqualTo(id);
        assertThat(notifications.publish(publication)).isEqualTo(id);
        assertThat(db.queryForObject("SELECT COUNT(*) FROM support_notifications WHERE title='回滚测试'",
                Long.class)).isOne();
    }

    @Test
    void administrativeChangesAreAuditedWithoutRequestBodiesOrCredentials() {
        var user = account(admin, "audit-target", "resource:admin");
        var campus = post(user, RESOURCES + "/campuses", Map.of("code", "HQ", "name", "主校区"));
        var users = get(admin, SUPPORT + "/audit-events?moduleCode=IDENTITY&actionCode=USER_CREATED&targetId=" + user.id());
        assertThat(users).hasSize(1);
        assertThat(users.at("/0/actorUserId").asLong()).isEqualTo(admin.id());
        assertThat(users.toString()).doesNotContain("Password123", user.token(), "audit-target");
        var spaces = get(admin, SUPPORT + "/audit-events?moduleCode=RESOURCE&actionCode=CAMPUS_CREATED&targetId="
                + campus.get("id").asLong());
        assertThat(spaces).hasSize(1);
        assertThat(spaces.at("/0/actorUserId").asLong()).isEqualTo(user.id());
        assertThat(spaces.toString()).doesNotContain(user.token());
    }
}
