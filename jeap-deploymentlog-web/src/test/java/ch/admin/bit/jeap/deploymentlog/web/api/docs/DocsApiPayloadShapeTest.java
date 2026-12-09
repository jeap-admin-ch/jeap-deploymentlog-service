package ch.admin.bit.jeap.deploymentlog.web.api.docs;

import ch.admin.bit.jeap.deploymentlog.web.api.docs.model.JiraProjectIssuesDto;
import ch.admin.bit.jeap.deploymentlog.web.api.docs.model.SystemIndexDto;
import ch.admin.bit.jeap.deploymentlog.web.api.docs.model.VersionFlowsDto;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

class DocsApiPayloadShapeTest {

    /**
     * The shape of payload version {@link DeploymentDigests#PAYLOAD_VERSION}.
     */
    private static final int VERSION = 3;
    private static final String SHAPE =
            "sha256:4acce1ac09d905986c11fc4d16edef00b3b9a345fd757a2e2c973a4241464aa2";

    @Test
    void aChangeOfTheDeploymentPayload_increasesThePayloadVersion() {
        assertThat(DeploymentDigests.PAYLOAD_VERSION + ":" + DocsApiPayloadShape.digest())
                .as("""
                        The deployment payload changed (records, enums or the bytes of the serialized DocsApiPayloadSamples, e.g. \
                        with a Jackson release): increase \
                        DeploymentDigests.PAYLOAD_VERSION, then set VERSION and SHAPE here to the new values. \
                        Shape: %s""".formatted(DocsApiPayloadShape.describe()))
                .isEqualTo(VERSION + ":" + SHAPE);
    }

    @Test
    void theCompleteSamples_setEveryValue_soThatTheirBytesShowHowTheMapperSerializesEachField() {
        // The first deployment sample and every index sample: a field left null would not show its serialization
        Stream.concat(Stream.of(DocsApiPayloadSamples.deploymentPayloads().getFirst()),
                        DocsApiPayloadSamples.indexPayloads().stream()
                                // Absent values on purpose, as the resources deliver them
                                .filter(sample -> !(sample instanceof VersionFlowsDto || sample instanceof SystemIndexDto
                                                    || sample instanceof JiraProjectIssuesDto)))
                .forEach(sample -> assertThat(new String(DocsApiEtagSupport.bytesOf(sample), StandardCharsets.UTF_8))
                        .as(sample.getClass().getSimpleName()).doesNotContain(":null"));
    }
}
