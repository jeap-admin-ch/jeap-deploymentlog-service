package ch.admin.bit.jeap.deploymentlog.mcp.tools;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.OffsetDateTime;

/**
 * Creates the {@link Source} of the tool results: the name of the instance and the time the data was read.
 */
@Component
public class SourceProvider {

    private final String name;
    private final Clock clock;

    @Autowired
    public SourceProvider(@Value("${spring.ai.mcp.server.name}") String name) {
        this(name, Clock.systemDefaultZone());
    }

    SourceProvider(String name, Clock clock) {
        this.name = name;
        this.clock = clock;
    }

    public Source current() {
        return new Source(name, OffsetDateTime.now(clock));
    }
}
