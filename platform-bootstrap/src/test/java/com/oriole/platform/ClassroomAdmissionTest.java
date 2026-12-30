package com.oriole.platform;

import com.oriole.platform.booking.api.RoomOccupancy;
import com.oriole.platform.classroom.service.ClassroomEventDelivery;
import com.oriole.platform.classroom.service.SeatDeliveryService;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpMethod;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.jdbc.core.JdbcTemplate;

import static org.assertj.core.api.Assertions.assertThat;

@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class ClassroomAdmissionTest extends PlatformApiTest {
    private static final String APPLICATIONS = "/api/classroom/applications";
    private static final Map<String, String> APPROVAL = Map.of("decision", "APPROVE", "comment", "同意");
    private final LocalDateTime start = LocalDateTime.now(ZoneId.of("Asia/Shanghai")).plusDays(1).withNano(0);

    @Autowired SeatDeliveryService delivery;
    @Autowired ClassroomEventDelivery events;
    @Autowired RoomOccupancy occupancy;
    @Autowired JdbcTemplate db;
    private Session admin, student, first, last;
    private Space space;
    private long school, department;

    @BeforeAll
    void prepare() {
        http.getRestTemplate().setRequestFactory(new JdkClientHttpRequestFactory());
        admin = bootstrap();
        student = account(admin, "student", "classroom:apply", "support:notification:read");
        first = account(admin, "first", "classroom:review:first");
        last = account(admin, "last", "classroom:review:final");
        space = space(admin);
        school = post(admin, IDENTITY + "/organizations", Map.of("code", "S", "name", "学院")).get("id").asLong();
        department = post(admin, IDENTITY + "/organizations",
                Map.of("code", "CS", "name", "计算机系", "parentId", school)).get("id").asLong();
        post(admin, membership(student, department), null);
    }

    @Test
    void deactivationDuringReviewIsFinalEvenIfRoomReopens() {
        long room = room("closed");
        var application = apply(student, room);
        post(first, APPLICATIONS + "/" + application.applicationId() + "/first-review", APPROVAL);
        changeStatus(room, "INACTIVE");
        post(last, APPLICATIONS + "/" + application.applicationId() + "/final-review", APPROVAL);
        checkConflict(application);
        changeStatus(room, "ACTIVE");
        assertThat(occupancy.occupy(application).outcome()).isEqualTo(RoomOccupancy.Outcome.CONFLICT);
        for (int i = 0; i < 5; i++) events.dispatch();
        var audit = get(admin, SUPPORT + "/audit-events?moduleCode=M2&targetId=" + application.applicationId());
        assertThat(audit).extracting(entry -> entry.at("/detail/status").asText())
                .containsExactly("SEAT_CONFLICT", "AWAITING_SEAT_CONFIRMATION", "FINAL_REVIEW", "FIRST_REVIEW");
    }

    @Test
    void onlyTheOriginalDirectMemberCanApplyAndReleaseAfterClosure() {
        long room = room("internal");
        restrict(room, department);
        var parent = account(admin, "parent", "classroom:apply");
        post(admin, membership(parent, school), null);
        for (Session outsider : new Session[]{parent, admin}) {
            assertThat(request(outsider, HttpMethod.POST, APPLICATIONS, form(room))
                    .getBody().get("code").asInt()).isEqualTo(8112);
        }
        assertThat(db.queryForObject("SELECT COUNT(*) FROM classroom_bookings WHERE room_id=?", Integer.class, room))
                .isZero();
        var application = apply(student, room);
        approve(application);
        delivery.dispatch();
        assertThat(status(application)).isEqualTo("CONFIRMED");
        changeStatus(room, "INACTIVE");
        restrict(room, school);
        assertThat(occupancy.occupy(application).outcome()).isEqualTo(RoomOccupancy.Outcome.CONFIRMED);
        post(student, APPLICATIONS + "/" + application.applicationId() + "/cancel", null);
        delivery.dispatch();
        assertThat(status(application)).isEqualTo("CANCELLED");
        assertThat(occupancy.occupy(application).outcome()).isEqualTo(RoomOccupancy.Outcome.RELEASED);
    }

    @Test
    void eligibilityIsCheckedAgainAfterFinalReview() {
        long room = room("reassigned");
        var application = apply(student, room);
        approve(application);
        restrict(room, school);
        checkConflict(application);
    }

    @Test
    void membershipRemovedBeforeDeliveryPreventsOccupation() {
        long room = room("membership");
        var applicant = account(admin, "leaving", "classroom:apply");
        post(admin, membership(applicant, department), null);
        restrict(room, department);
        var application = apply(applicant, room);
        approve(application);
        ok(admin, HttpMethod.DELETE, membership(applicant, department), null);
        checkConflict(application);
    }

    @Test
    void wrongFloorAndInactiveParentsAreUnavailable() {
        var other = post(admin, RESOURCES + "/buildings/" + space.building() + "/floors",
                Map.of("code", "B", "name", "另一层"));
        long room = post(admin, RESOURCES + "/floors/" + other.get("id").asLong() + "/rooms",
                Map.of("code", "B1", "name", "教室", "roomType", "CLASSROOM")).get("id").asLong();
        assertThat(request(student, HttpMethod.POST, APPLICATIONS, form(room))
                .getBody().get("code").asInt()).isEqualTo(8112);
        var application = apply(student, space.room());
        approve(application);
        try {
            db.update("UPDATE resource_campuses SET status='INACTIVE' WHERE id=?", space.campus());
            assertThat(request(student, HttpMethod.POST, APPLICATIONS, form(space.room()))
                    .getBody().get("code").asInt()).isEqualTo(8112);
            db.update("UPDATE resource_campuses SET status='ACTIVE' WHERE id=?", space.campus());
            db.update("UPDATE resource_buildings SET status='INACTIVE' WHERE id=?", space.building());
            checkConflict(application);
        } finally {
            db.update("UPDATE resource_campuses SET status='ACTIVE' WHERE id=?", space.campus());
            db.update("UPDATE resource_buildings SET status='ACTIVE' WHERE id=?", space.building());
        }
    }

    @Test
    void noApplicantCannotOccupyRestrictedRoom() {
        long room = room("legacy");
        restrict(room, department);
        var request = new RoomOccupancy.Request(UUID.randomUUID().toString(), room, start, start.plusHours(1));
        assertThat(occupancy.occupy(request).outcome()).isEqualTo(RoomOccupancy.Outcome.CONFLICT);
    }

    private long room(String code) {
        return post(admin, RESOURCES + "/floors/" + space.floor() + "/rooms",
                Map.of("code", code, "name", code, "roomType", "CLASSROOM")).get("id").asLong();
    }

    private String membership(Session actor, long organization) {
        return IDENTITY + "/users/" + actor.id() + "/organizations/" + organization;
    }

    private void restrict(long room, long organization) {
        ok(admin, HttpMethod.PUT, RESOURCES + "/rooms/" + room + "/organization", Map.of("organizationId", organization));
    }

    private void changeStatus(long room, String status) {
        ok(admin, HttpMethod.PATCH, RESOURCES + "/rooms/" + room + "/status", Map.of("status", status));
    }

    private Map<String, Object> form(long room) {
        return Map.of("roomId", room, "floorId", space.floor(), "purpose", "讨论", "startsAt", start,
                "endsAt", start.plusHours(1), "applicantId", student.id());
    }

    private RoomOccupancy.Request apply(Session applicant, long room) {
        var result = post(applicant, APPLICATIONS, form(room));
        assertThat(result.get("applicantId").asLong()).isEqualTo(applicant.id());
        return new RoomOccupancy.Request(result.get("id").asText(), room, start, start.plusHours(1));
    }

    private void approve(RoomOccupancy.Request application) {
        String path = APPLICATIONS + "/" + application.applicationId();
        post(first, path + "/first-review", APPROVAL);
        assertThat(post(last, path + "/final-review", APPROVAL).asText()).isEqualTo("AWAITING_SEAT_CONFIRMATION");
    }

    private String status(RoomOccupancy.Request application) {
        return db.queryForObject("SELECT status FROM classroom_bookings WHERE id=?", String.class, application.applicationId());
    }

    private void checkConflict(RoomOccupancy.Request application) {
        delivery.dispatch();
        delivery.dispatch();
        assertThat(status(application)).isEqualTo("SEAT_CONFLICT");
        assertThat(db.queryForList("SELECT outcome FROM seat_classroom_occupancies WHERE application_id=?",
                String.class, application.applicationId())).containsExactly("CONFLICT");
        assertThat(db.queryForObject("SELECT seat_attempts FROM classroom_bookings WHERE id=?",
                Integer.class, application.applicationId())).isOne();
    }
}
