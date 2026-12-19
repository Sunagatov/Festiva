package com.festiva.importing;

import com.festiva.friend.entity.Friend;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PendingIcsImportServiceTest {
    private final PendingIcsImportRepository repository = mock(PendingIcsImportRepository.class);
    private final Clock clock = Clock.fixed(Instant.parse("2026-12-10T12:00:00Z"), ZoneOffset.UTC);
    private final PendingIcsImportService service = new PendingIcsImportService(repository, clock);

    @Test
    void expiredImportIsRejectedEvenBeforeMongoTtlDeletesIt() {
        var pending = pendingImport();
        pending.setCreatedAt(LocalDateTime.now(clock).minusHours(2));
        when(repository.findByUserId(1L)).thenReturn(Optional.of(pending));

        assertThat(service.get(1L)).isNull();
    }

    @Test
    void expiryIsEnforcedAtExactlyOneHour() {
        var pending = pendingImport();
        pending.setCreatedAt(LocalDateTime.now(clock).minusHours(1));
        when(repository.findByUserId(1L)).thenReturn(Optional.of(pending));
        assertThat(service.get(1L)).isNull();

        pending.setCreatedAt(pending.getCreatedAt().plusNanos(1));
        assertThat(service.get(1L)).isSameAs(pending);
    }

    @Test
    void absentImportIsRejected() {
        when(repository.findByUserId(1L)).thenReturn(Optional.empty());
        assertThat(service.get(1L)).isNull();
    }

    @Test
    void savedImportUsesTheSameClockAsExpiry() {
        when(repository.save(org.mockito.ArgumentMatchers.any())).thenAnswer(call -> {
            PendingIcsImport preview = call.getArgument(0);
            preview.setId("current");
            return preview;
        });
        assertThat(service.save(1L, pendingImport().getFriends())).isEqualTo("current");
        var saved = ArgumentCaptor.forClass(PendingIcsImport.class);
        verify(repository).save(saved.capture());
        assertThat(saved.getValue().getCreatedAt()).isEqualTo(LocalDateTime.now(clock));
        assertThat(saved.getValue().getUserId()).isEqualTo(1L);
    }

    @Test
    void importWithoutCreationTimeCannotRemainValidIndefinitely() {
        var pending = pendingImport();
        pending.setCreatedAt(null);
        when(repository.findByUserId(1L)).thenReturn(Optional.of(pending));

        assertThat(service.get(1L)).isNull();
    }

    @Test
    void futurePreviewIsRejected() {
        var pending = pendingImport();
        pending.setCreatedAt(LocalDateTime.now(clock).plusMinutes(1));
        when(repository.findByUserId(1L)).thenReturn(Optional.of(pending));
        assertThat(service.get(1L)).isNull();
    }

    private static PendingIcsImport pendingImport() {
        return new PendingIcsImport(1L, List.of(new Friend("Alice", LocalDate.of(1990, 1, 1))));
    }
}
