package re.neotamia.nightconfig.core;

import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/** Live read-only view that also forwards comments and their layout. */
final class UnmodifiableCommentedConfigView extends UnmodifiableConfigView<CommentedConfig>
        implements UnmodifiableCommentedConfig {

    UnmodifiableCommentedConfigView(CommentedConfig config) {
        super(config);
    }

    @Override
    public String getHeaderComment() {
        return config.getHeaderComment();
    }

    @Override
    public Optional<String> getOptionalHeaderComment() {
        return config.getOptionalHeaderComment();
    }

    @Override
    public UnmodifiableCommentLayout getCommentLayout() {
        return UnmodifiableCommentLayout.view(config.getCommentLayout());
    }

    @Override
    public String getComment(List<String> path) {
        return config.getComment(path);
    }

    @Override
    public boolean containsComment(List<String> path) {
        return config.containsComment(path);
    }

    @Override
    public Map<String, String> commentMap() {
        return Collections.unmodifiableMap(config.commentMap());
    }

    @Override
    public Map<String, CommentNode> getComments() {
        return config.getComments();
    }

    @Override
    public Set<? extends UnmodifiableCommentedConfig.Entry> entrySet() {
        return config.entrySet();
    }
}
