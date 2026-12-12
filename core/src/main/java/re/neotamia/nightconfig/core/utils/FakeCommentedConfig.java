package re.neotamia.nightconfig.core.utils;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import re.neotamia.nightconfig.core.CommentLayout;
import re.neotamia.nightconfig.core.CommentedConfig;
import re.neotamia.nightconfig.core.Config;
import re.neotamia.nightconfig.core.UnmodifiableCommentedConfig;

import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * A fake CommentedConfig that wraps a config that doesn't support comments.
 *
 * @author TheElectronWill
 */
public final class FakeCommentedConfig extends ConfigWrapper<Config> implements CommentedConfig {
	/**
	 * Creates a FakeUnmodifiableCommentedConfig that gets all its values from the given config.
	 * The FakeUnmodifiableCommentedConfig implements CommentedConfig but all operations on
	 * comments do nothing.
	 *
	 * @param config the config to use for the values
	 */
	public FakeCommentedConfig(Config config) {
		super(config);
	}

	/** @return the underlying non-commented configuration */
	public Config unwrap() {
		return config;
	}

    @Override
    public @Nullable String getHeaderComment() {
        return null;
    }

    @Override
    public @Nullable CommentLayout getCommentLayout() {
        return null;
    }

    @Override
    public @Nullable String setHeaderComment(@NotNull String comment) {
        return null;
    }

    @Override
    public @Nullable String removeHeaderComment() {
        return null;
    }

    @Override
	public String getComment(List<String> path) {
		return null;
	}

	@Override
	public boolean containsComment(List<String> path) {
		return false;
	}

	@Override
	public String setComment(List<String> path, String comment) {
		return null;
	}

	@Override
	public String removeComment(List<String> path) {
		return null;
	}

	@Override
	public void clearComments() {}

	@Override
	public Map<String, CommentNode> getComments() {
		return Collections.emptyMap();
	}

	@Override
	public void putAllComments(Map<String, CommentNode> comments) {}

	@Override
	public void putAllComments(UnmodifiableCommentedConfig commentedConfig) {}

	@Override
	public Map<String, String> commentMap() {
		return Collections.emptyMap();
	}

	@Override
	public Set<? extends CommentedConfig.Entry> entrySet() {
		return new TransformingSet<>(config.entrySet(), FakeCommentedEntry::new, o -> null, o -> o);
	}

    private record FakeCommentedEntry(Config.Entry entry) implements CommentedConfig.Entry {

        @Override
        public String getComment() {
            return null;
        }

        @Override
        public String getKey() {
            return entry.getKey();
        }

        @Override
        public <T> T getRawValue() {
            return entry.getRawValue();
        }

        @Override
        public String setComment(String comment) {
            return null;
        }

        @Override
        public String removeComment() {
            return null;
        }

        @Override
        public <T> T setValue(Object value) {
            return entry.setValue(value);
        }
    }

	@Override
	public CommentedConfig createSubConfig() {
		return CommentedConfig.fake(super.createSubConfig());
	}
}
