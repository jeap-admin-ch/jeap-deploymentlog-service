package ch.admin.bit.jeap.deploymentlog.domain;

import java.time.Instant;
import java.util.Arrays;
import java.util.Objects;
import java.util.Optional;

/**
 * The stored docs API indexes (systems, Jira projects), computed in the background and served from the database.
 */
public interface DocsIndexSnapshotRepository {

    /**
     * @return the index, if it was computed
     */
    Optional<IndexSnapshot> find(String indexName);

    /**
     * Replaces the stored index; the row of every index exists.
     */
    void save(String indexName, IndexSnapshot snapshot);

    /**
     * @param fingerprint the fingerprint of the instance that computed the index
     * @param entityTag   the entity tag of {@code body}
     * @param body        the serialized index
     */
    record IndexSnapshot(String fingerprint, String entityTag, byte[] body, Instant computedAt) {

        @Override
        public boolean equals(Object o) {
            return o instanceof IndexSnapshot(String otherFingerprint, String otherEntityTag, byte[] otherBody,
                                              Instant otherComputedAt)
                   && Objects.equals(fingerprint, otherFingerprint)
                   && Objects.equals(entityTag, otherEntityTag)
                   && Arrays.equals(body, otherBody)
                   && Objects.equals(computedAt, otherComputedAt);
        }

        @Override
        public int hashCode() {
            return 31 * Objects.hash(fingerprint, entityTag, computedAt) + Arrays.hashCode(body);
        }

        @Override
        public String toString() {
            return "IndexSnapshot[fingerprint=" + fingerprint + ", entityTag=" + entityTag + ", body="
                   + (body == null ? null : body.length + " bytes") + ", computedAt=" + computedAt + "]";
        }
    }
}
