package com.festiva.notification;

import org.junit.jupiter.api.Test;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.scheduling.support.CronExpression;

import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;

class BirthdayReminderScheduleTest {
    @Test
    void scheduledTicksReachTheSelectedLocalHourInAllCurrentIanaZones() throws Exception {
        var schedule = BirthdayReminder.class.getMethod("checkBirthdays").getAnnotation(Scheduled.class);
        var cron = CronExpression.parse(schedule.cron());
        for (String name : ZoneId.getAvailableZoneIds().stream().sorted().toList()) {
            for (LocalDate date : new LocalDate[]{LocalDate.of(2026, 1, 15), LocalDate.of(2026, 7, 15)}) {
                var due = date.atTime(9, 0).atZone(ZoneId.of(name)).withZoneSameInstant(ZoneOffset.UTC);
                assertThat(cron.next(due.minusSeconds(1)))
                        .as("09:00 in %s on %s", name, date).isEqualTo(due);
            }
        }
    }
}
