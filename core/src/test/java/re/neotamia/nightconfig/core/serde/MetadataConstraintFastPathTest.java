package re.neotamia.nightconfig.core.serde;

import org.junit.jupiter.api.Test;
import re.neotamia.nightconfig.core.CommentedConfig;
import re.neotamia.nightconfig.core.serde.constraints.ConstraintModels.Backup;
import re.neotamia.nightconfig.core.serde.constraints.ConstraintModels.Plain;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * The fast path of the metadata layer (contract M10, FR-016): a write of a model that reaches no constraint takes no snapshot of its destination, and
 * a write without a candidate takes none either.
 */
class MetadataConstraintFastPathTest {

    private final SerdeMetadata metadata = SerdeMetadata.of(ConfigKeyDescriber.of(ObjectSerializer.standard()).orElseThrow());

    @Test
    void aWriteWithoutConstraintTakesNoSnapshot() {
        CommentedConfig destination = CommentedConfig.inMemory();
        for (int i = 0; i < 100; i++) {
            destination.set("key" + i, i);
        }
        long before = ConstraintCheck.WriteSnapshot.TAKEN.get();
        metadata.planWrite(new Plain(), destination).applyComments(destination);
        assertEquals(before, ConstraintCheck.WriteSnapshot.TAKEN.get());
    }

    @Test
    void aWriteWithConstraintsButNoCandidateTakesNoSnapshot() {
        long before = ConstraintCheck.WriteSnapshot.TAKEN.get();
        metadata.planWrite(new Backup(1), CommentedConfig.inMemory());
        assertEquals(before, ConstraintCheck.WriteSnapshot.TAKEN.get());
    }
}
