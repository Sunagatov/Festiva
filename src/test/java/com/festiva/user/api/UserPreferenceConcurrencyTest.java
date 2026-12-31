package com.festiva.user.api;

import com.festiva.i18n.Lang;
import com.festiva.user.UserPreference;
import com.festiva.user.UserPreferenceRepository;
import com.mongodb.client.result.UpdateResult;
import org.junit.jupiter.api.Test;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.UpdateDefinition;

import java.time.LocalDate;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class UserPreferenceConcurrencyTest {
    @Test
    void aSettingsWriteMustNotEraseAReminderCompletionWrittenBeforeIt() {
        var repository = mock(UserPreferenceRepository.class);
        var mongo = mock(MongoTemplate.class);
        var stored = new UserPreference(1L, Lang.EN, 9, "UTC", null);
        var service = new UserPreferenceService(repository, mongo);
        var completed = LocalDate.of(2026, 12, 10);
        var interleaved = new AtomicBoolean();
        when(mongo.updateFirst(any(Query.class), any(UpdateDefinition.class), eq(UserPreference.class)))
                .thenAnswer(invocation -> {
                    var set = invocation.<UpdateDefinition>getArgument(1).getUpdateObject().get("$set", org.bson.Document.class);
                    stored.setLastNotifiedDate((LocalDate) set.get("lastNotifiedDate"));
                    return UpdateResult.acknowledged(1L, 1L, null);
                });
        when(mongo.upsert(any(Query.class), any(UpdateDefinition.class), eq(UserPreference.class)))
                .thenAnswer(invocation -> {
                    // Both actors reach the persistence boundary independently.
                    // Complete the reminder before committing the settings write.
                    if (interleaved.compareAndSet(false, true)) service.markLastNotifiedDate(1L, completed);
                    var set = invocation.<UpdateDefinition>getArgument(1).getUpdateObject().get("$set", org.bson.Document.class);
                    if (set.containsKey("lang")) stored.setLang((Lang) set.get("lang"));
                    if (set.containsKey("lastNotifiedDate")) stored.setLastNotifiedDate((LocalDate) set.get("lastNotifiedDate"));
                    return UpdateResult.acknowledged(1L, 1L, null);
                });
        service.setLanguage(1L, Lang.RU);
        assertThat(stored.getLang()).isEqualTo(Lang.RU);
        assertThat(stored.getLastNotifiedDate()).isEqualTo(completed);
        verifyNoInteractions(repository);
    }

    @Test
    void reminderCompletionDoesNotOverwriteUnrelatedSettings() {
        var repository = mock(UserPreferenceRepository.class);
        var mongo = mock(MongoTemplate.class);
        var service = new UserPreferenceService(repository, mongo);
        var captured = new AtomicReference<UpdateDefinition>();
        when(mongo.updateFirst(any(Query.class), any(UpdateDefinition.class), eq(UserPreference.class)))
                .thenAnswer(invocation -> { captured.set(invocation.getArgument(1)); return UpdateResult.acknowledged(1L, 1L, null); });
        service.markLastNotifiedDate(1L, LocalDate.of(2026, 12, 10));
        assertThat(captured.get().getUpdateObject().get("$set", org.bson.Document.class))
                .containsOnlyKeys("lastNotifiedDate");
        verifyNoInteractions(repository);
    }
}
