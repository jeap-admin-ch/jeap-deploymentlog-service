package ch.admin.bit.jeap.deploymentlog.web.api.docs;

import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;

/**
 * The time zone of the docs API: timestamps carry their offset in it, and a day of the deployment days is a calendar
 * day in it. Fixed rather than the JVM's, so that payloads and their entity tags do not depend on where an instance
 * runs.
 */
final class DocsApiTime {

    static final ZoneId ZONE = ZoneId.of("Europe/Zurich");

    private DocsApiTime() {
    }

    static OffsetDateTime of(ZonedDateTime timestamp) {
        return timestamp == null ? null : timestamp.withZoneSameInstant(ZONE).toOffsetDateTime();
    }
}
