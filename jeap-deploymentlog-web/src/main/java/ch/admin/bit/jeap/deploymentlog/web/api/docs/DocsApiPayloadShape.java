package ch.admin.bit.jeap.deploymentlog.web.api.docs;

import ch.admin.bit.jeap.deploymentlog.web.api.docs.model.CurrentStateDto;
import ch.admin.bit.jeap.deploymentlog.web.api.docs.model.DeploymentPayloadDto;
import ch.admin.bit.jeap.deploymentlog.web.api.docs.model.JiraProjectIndexDto;
import ch.admin.bit.jeap.deploymentlog.web.api.docs.model.JiraProjectIssuesDto;
import ch.admin.bit.jeap.deploymentlog.web.api.docs.model.SystemIndexDto;
import ch.admin.bit.jeap.deploymentlog.web.api.docs.model.VersionFlowsDto;

import java.lang.reflect.ParameterizedType;
import java.lang.reflect.RecordComponent;
import java.lang.reflect.Type;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * The shape of the deployment payload: its records' components in order, with their types, and the constants of its
 * enums, plus the serialized bytes of fixed sample payloads ({@link DocsApiPayloadSamples}), which show what the mapper
 * makes of them. A change of the shape changes the serialized payloads, and thus the stored digests: it is part of
 * {@link DeploymentDigests#fingerprint()}. A Jackson release that serializes the samples as before changes nothing.
 */
final class DocsApiPayloadShape {

    private DocsApiPayloadShape() {
    }

    static String describe() {
        return describe(DeploymentPayloadDto.class, new HashSet<>())
               + "|samples=" + serialized(DocsApiPayloadSamples.deploymentPayloads());
    }

    static String digest() {
        return DocsApiEtagSupport.entityTagOfBytes(describe().getBytes(StandardCharsets.UTF_8));
    }

    /**
     * The shape of the stored indexes and of the resources they list the tags of, for the fingerprint of the stored
     * indexes.
     */
    static String indexDigest() {
        String shapes = Stream.of(SystemIndexDto.class, CurrentStateDto.class, VersionFlowsDto.class,
                        JiraProjectIndexDto.class, JiraProjectIssuesDto.class)
                .map(type -> describe(type, new HashSet<>()))
                .collect(Collectors.joining("|"))
                + "|samples=" + serialized(DocsApiPayloadSamples.indexPayloads());
        return DocsApiEtagSupport.entityTagOfBytes(shapes.getBytes(StandardCharsets.UTF_8));
    }

    private static String serialized(Object samples) {
        return new String(DocsApiEtagSupport.bytesOf(samples), StandardCharsets.UTF_8);
    }

    private static String describe(Type type, Set<Class<?>> described) {
        if (type instanceof ParameterizedType parameterized) {
            return describe(parameterized.getRawType(), described) + Arrays.stream(parameterized.getActualTypeArguments())
                    .map(argument -> describe(argument, described))
                    .collect(Collectors.joining(",", "<", ">"));
        }
        if (!(type instanceof Class<?> type1)) {
            return type.getTypeName();
        }
        if (!described.add(type1)) {
            return type1.getSimpleName();
        }
        if (type1.isRecord()) {
            return type1.getSimpleName() + Arrays.stream(type1.getRecordComponents())
                    .map(component -> describe(component, described))
                    .collect(Collectors.joining(",", "(", ")"));
        }
        if (type1.isEnum()) {
            return type1.getSimpleName() + Arrays.stream(type1.getEnumConstants())
                    .map(constant -> ((Enum<?>) constant).name())
                    .collect(Collectors.joining(",", "{", "}"));
        }
        return type1.getName();
    }

    private static String describe(RecordComponent component, Set<Class<?>> described) {
        return component.getName() + ":" + describe(component.getGenericType(), described);
    }
}
