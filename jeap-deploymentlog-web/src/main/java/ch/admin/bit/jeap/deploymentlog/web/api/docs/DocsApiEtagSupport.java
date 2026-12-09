package ch.admin.bit.jeap.deploymentlog.web.api.docs;

import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Component;
import org.springframework.web.context.request.ServletWebRequest;
import org.springframework.web.context.request.WebRequest;
import tools.jackson.databind.json.JsonMapper;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.Objects;

/**
 * Entity tags and conditional requests for the docs API.
 * <p>
 * A tag is always {@code sha256:<hex>} over the serialized body, so the tag an index lists for a resource is the tag
 * that resource answers with, as long as both are computed from the same body - which is why the indexes build every
 * resource they list with the same code as the resource itself. Bodies and the database hold the tag as is; only the
 * {@code ETag} header quotes it ({@code "sha256:<hex>"}), as HTTP requires.
 * <p>
 * The bodies are serialized with a mapper of their own, with Jackson's defaults: the stored tags must not change with
 * the application's {@code spring.jackson.*} settings.
 */
@Component
class DocsApiEtagSupport {

    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    byte[] serialize(Object body) {
        return bytesOf(body);
    }

    /**
     * The bytes of {@code body}, as every docs API body is serialized.
     */
    static byte[] bytesOf(Object body) {
        return MAPPER.writeValueAsBytes(body);
    }

    String entityTagOf(Object body) {
        return entityTagOfBytes(serialize(body));
    }

    static String entityTagOfBytes(byte[] serializedBody) {
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256").digest(serializedBody);
            return "sha256:" + HexFormat.of().formatHex(hash);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    /**
     * The value of the {@code ETag} header for {@code entityTag}: the tag quoted, as HTTP requires.
     */
    static String headerValue(String entityTag) {
        return "\"" + entityTag + "\"";
    }

    /**
     * Answers with the body and its entity tag, or with {@code 304} and an empty body when the caller already has it.
     * Serializes {@code body} exactly once.
     *
     * @return the response, or null when the prepared {@code 304} is to be sent
     */
    ResponseEntity<byte[]> respond(WebRequest request, Object body) {
        byte[] serialized = serialize(body);
        String entityTag = entityTagOfBytes(serialized);
        if (request.checkNotModified(headerValue(entityTag))) {
            // Spring writes the 304 itself, bypassing the ResponseEntity, so the directive is repeated here
            setNoCache(request);
            return null;
        }
        return ResponseEntity.ok()
                .contentType(MediaType.APPLICATION_JSON)
                .eTag(headerValue(entityTag))
                .cacheControl(CacheControl.noCache())
                .body(serialized);
    }

    /**
     * A body serialized once, with its entity tag.
     */
    record Serialized(String entityTag, byte[] body) {

        @Override
        public boolean equals(Object o) {
            return o instanceof Serialized(String otherEntityTag, byte[] otherBody)
                   && Objects.equals(entityTag, otherEntityTag)
                   && Arrays.equals(body, otherBody);
        }

        @Override
        public int hashCode() {
            return 31 * Objects.hashCode(entityTag) + Arrays.hashCode(body);
        }

        @Override
        public String toString() {
            return "Serialized[entityTag=" + entityTag + ", body="
                   + (body == null ? null : body.length + " bytes") + "]";
        }
    }

    Serialized serialized(Object body) {
        byte[] bytes = serialize(body);
        return new Serialized(entityTagOfBytes(bytes), bytes);
    }

    /**
     * Answers with the serialized body and its entity tag, or with {@code 304} and an empty body.
     *
     * @return the response, or null when the prepared {@code 304} is to be sent
     */
    ResponseEntity<byte[]> respond(WebRequest request, Serialized serialized) {
        if (notModified(request, serialized.entityTag())) {
            return null;
        }
        return ResponseEntity.ok()
                .contentType(MediaType.APPLICATION_JSON)
                .eTag(headerValue(serialized.entityTag()))
                .cacheControl(CacheControl.noCache())
                .body(serialized.body());
    }

    /**
     * Answers {@code 304} if the caller already has the resource with this entity tag; the tag is the stored one or
     * one computed for the payload without itself, not the digest of the body.
     *
     * @return true when the prepared {@code 304} is to be sent
     */
    boolean notModified(WebRequest request, String entityTag) {
        if (request.checkNotModified(headerValue(entityTag))) {
            setNoCache(request);
            return true;
        }
        return false;
    }

    /**
     * Answers with the body under the given entity tag.
     */
    ResponseEntity<byte[]> respond(String entityTag, Object body) {
        return ResponseEntity.ok()
                .contentType(MediaType.APPLICATION_JSON)
                .eTag(headerValue(entityTag))
                .cacheControl(CacheControl.noCache())
                .body(serialize(body));
    }

    private static void setNoCache(WebRequest request) {
        if (request instanceof ServletWebRequest servletWebRequest) {
            HttpServletResponse response = servletWebRequest.getResponse();
            if (response != null) {
                response.setHeader(HttpHeaders.CACHE_CONTROL, CacheControl.noCache().getHeaderValue());
            }
        }
    }
}
