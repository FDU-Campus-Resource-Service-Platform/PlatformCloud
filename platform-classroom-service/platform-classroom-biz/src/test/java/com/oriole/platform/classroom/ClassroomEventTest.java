package com.oriole.platform.classroom;

import com.oriole.platform.classroom.api.ClassroomModels.Apply;
import com.oriole.platform.classroom.api.ClassroomModels.Decision;
import com.oriole.platform.classroom.api.ClassroomModels.Review;
import com.oriole.platform.classroom.repository.ClassroomEventMapper;
import com.oriole.platform.classroom.service.ClassroomBookingService;
import com.oriole.platform.classroom.service.ClassroomEventDelivery;
import com.oriole.platform.common.api.R;
import com.oriole.platform.resource.api.ResourceCatalogClient;
import com.oriole.platform.resource.api.ResourceModels.RoomView;
import com.oriole.platform.support.api.SupportClient;
import com.oriole.platform.support.api.SupportModels.Publication;
import feign.FeignException;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

@ActiveProfiles("test")
@SpringBootTest(properties = "spring.datasource.url=jdbc:h2:mem:classroom_events;MODE=MySQL;DATABASE_TO_LOWER=TRUE")
class ClassroomEventTest {
    @Autowired JdbcTemplate db;
    @Autowired ClassroomBookingService bookings;
    @Autowired ClassroomEventMapper events;
    @MockBean SupportClient support;
    @MockBean ResourceCatalogClient catalog;

    @BeforeEach
    void prepare() {
        db.update("DELETE FROM classroom_events");
        db.update("DELETE FROM classroom_bookings");
        when(catalog.listRooms(2)).thenReturn(R.ok(List.of(new RoomView(3L, 2L, "A", "A", "CLASSROOM", "ACTIVE"))));
    }

    private String submit() {
        var start = LocalDateTime.now(ZoneId.of("Asia/Shanghai")).plusDays(1).withNano(0);
        return bookings.apply(1, new Apply(2, 3, "私人申请用途", start, start.plusHours(1))).id();
    }

    @Test
    void durablePublicationIsOrderedAndOmitsSensitiveText() {
        String id = submit();
        bookings.review(id, 2, new Review(Decision.APPROVE, "内部审批意见"), false);
        bookings.cancel(id, 1);
        var sender = new ClassroomEventDelivery(events, support, "test-only");
        when(support.publish(eq("test-only"), any())).thenThrow(mock(FeignException.class))
                .thenReturn(R.ok("another-request"))
                .thenAnswer(call -> R.ok(call.<Publication>getArgument(1).audit().requestId()));
        sender.dispatch();
        sender.dispatch();
        verify(support, times(1)).publish(anyString(), any());
        var restarted = new ClassroomEventDelivery(events, support, "test-only");
        for (int retry = 0; retry < 2; retry++) {
            db.update("UPDATE classroom_events SET next_attempt_at=NULL");
            restarted.dispatch();
        }
        restarted.dispatch();
        restarted.dispatch();
        restarted.dispatch();
        var sent = ArgumentCaptor.forClass(Publication.class);
        verify(support, times(5)).publish(eq("test-only"), sent.capture());
        var values = sent.getAllValues();
        assertThat(values.get(0)).isEqualTo(values.get(1)).isEqualTo(values.get(2));
        assertThat(values).extracting(p -> p.audit().actionCode())
                .containsExactly("SUBMITTED", "SUBMITTED", "SUBMITTED", "FIRST_APPROVE", "CANCELLED");
        assertThat(values).extracting(p -> p.audit().actorUserId()).containsExactly(1L, 1L, 1L, 2L, 1L);
        for (var publication : values) {
            assertThat(publication.notification().recipientUserId()).isEqualTo(1L);
            assertThat(publication.audit().targetId()).isEqualTo(id);
            assertThat(publication.toString()).doesNotContain("私人申请用途", "内部审批意见");
        }
        assertThat(db.queryForObject("SELECT COUNT(*) FROM classroom_events WHERE delivered_at IS NULL",
                Integer.class)).isZero();
    }

    @Test
    void failedEventInsertRollsBackCancellation() {
        String id = submit();
        db.update("UPDATE classroom_events SET status='CANCELLED' WHERE application_id=?", id);
        assertThatThrownBy(() -> bookings.cancel(id, 1)).isInstanceOf(DuplicateKeyException.class);
        assertThat(db.queryForObject("SELECT status FROM classroom_bookings WHERE id=?", String.class, id))
                .isEqualTo("FIRST_REVIEW");
    }
}
