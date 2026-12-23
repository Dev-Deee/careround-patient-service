package com.dayo.careround.patientservice.grpc;

import com.dayo.careround.patientservice.exception.RoundServiceUnavailableException;
import com.dayo.careround.roundservice.grpc.DischargeNoteResponse;
import com.dayo.careround.roundservice.grpc.DischargeNoteServiceGrpc;
import io.grpc.Status;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.*;

class DischargeNoteClientTest {

    private final DischargeNoteServiceGrpc.DischargeNoteServiceBlockingStub stub = mock(DischargeNoteServiceGrpc.DischargeNoteServiceBlockingStub.class);
    private final DischargeNoteClient client = new DischargeNoteClient();

    @BeforeEach
    void setUp() {
        when(stub.withDeadlineAfter(anyLong(), any())).thenReturn(stub);
        ReflectionTestUtils.setField(client, "stub", stub);
        ReflectionTestUtils.setField(client, "deadlineMs", 5000L);
    }

    @Test
    void anUnreachableRoundServiceIsUnavailableNotNoNote() {
        when(stub.hasCommittedDischargeNote(any())).thenThrow(Status.UNAVAILABLE.asRuntimeException());
        assertThatThrownBy(() -> client.check(UUID.randomUUID(), Instant.EPOCH)).isInstanceOf(RoundServiceUnavailableException.class);
    }

    @Test
    void aTimeoutIsUnavailableToo() {
        when(stub.hasCommittedDischargeNote(any())).thenThrow(Status.DEADLINE_EXCEEDED.asRuntimeException());
        assertThatThrownBy(() -> client.check(UUID.randomUUID(), null)).isInstanceOf(RoundServiceUnavailableException.class);
    }

    @Test
    void anUnreadableAnswerFailsClosed() {
        when(stub.hasCommittedDischargeNote(any())).thenReturn(DischargeNoteResponse.newBuilder().setFound(true).setNoteId("x").build());
        assertThatThrownBy(() -> client.check(UUID.randomUUID(), null)).isInstanceOf(RoundServiceUnavailableException.class);
    }

    @Test
    void aFoundNoteIsReturnedAndTheBoundIsSent() {
        UUID note = UUID.randomUUID();
        Instant since = Instant.parse("2026-12-20T08:00:00Z");
        when(stub.hasCommittedDischargeNote(any())).thenReturn(DischargeNoteResponse.newBuilder().setFound(true)
                .setNoteId(note.toString()).setCommittedAt("2026-12-21T08:00:00Z").build());

        var check = client.check(UUID.randomUUID(), since);

        assertThat(check.noteId()).contains(note);
        assertThat(check.committedAt()).isEqualTo(Instant.parse("2026-12-21T08:00:00Z"));
        verify(stub).hasCommittedDischargeNote(argThat(r -> r.getSince().equals(since.toString())));
    }

    @Test
    void notFoundIsEmpty() {
        when(stub.hasCommittedDischargeNote(any())).thenReturn(DischargeNoteResponse.newBuilder().setFound(false).build());
        assertThat(client.check(UUID.randomUUID(), null).noteId()).isEmpty();
    }
}
