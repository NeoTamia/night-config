package re.neotamia.nightconfig.core.file;

import org.jetbrains.annotations.Nullable;
import re.neotamia.nightconfig.core.CommentLayout;
import re.neotamia.nightconfig.core.CommentedConfig;
import re.neotamia.nightconfig.core.Config;
import re.neotamia.nightconfig.core.UnmodifiableCommentedConfig;
import re.neotamia.nightconfig.core.UnmodifiableConfig;
import re.neotamia.nightconfig.core.utils.ConcurrentCommentedConfigWrapper;
import re.neotamia.nightconfig.core.utils.ObservedMap;

import java.io.File;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

/**
 * @author TheElectronWill
 */
final class AutosaveCommentedFileConfig extends ConcurrentCommentedConfigWrapper<CommentedFileConfig>
		implements CommentedFileConfig {
	private final Runnable autoSaveListener; // called on automatic save

	AutosaveCommentedFileConfig(CommentedFileConfig fileConfig, Runnable autosaveListener) {
		super(fileConfig);
		this.autoSaveListener = autosaveListener;
	}

	private void autoSave() {
		save();
		autoSaveListener.run();
	}

	@Override
	public void save() {
		config.save();
	}

	@Override
	public <T> T set(List<String> path, Object value) {
		T result = super.set(path, value);
		autoSave();
		return result;
	}

	@Override
	public boolean add(List<String> path, Object value) {
		boolean result = super.add(path, value);
		autoSave();
		return result;
	}

	@Override
	public <T> T remove(List<String> path) {
		T result = super.remove(path);
		autoSave();
		return result;
	}

	@Override
	public String setComment(List<String> path, String comment) {
		String result = super.setComment(path, comment);
		autoSave();
		return result;
	}

	@Override
	public String removeComment(List<String> path) {
		String result = super.removeComment(path);
		autoSave();
		return result;
	}

	@Override
	public void removeAll(UnmodifiableConfig config) {
		super.removeAll(config);
		autoSave();
	}

	@Override
	public void putAll(UnmodifiableConfig config) {
		super.putAll(config);
		autoSave();
	}

	@Override
	public void clear() {
		super.clear();
		autoSave();
	}

	@Override
	public void clearComments() {
		super.clearComments();
		autoSave();
	}

	@Override
	public void putAllComments(UnmodifiableCommentedConfig commentedConfig) {
		super.putAllComments(commentedConfig);
		autoSave();
	}

	@Override
	public void putAllComments(Map<String, CommentNode> comments) {
		super.putAllComments(comments);
		autoSave();
	}

	@Override
	public @Nullable CommentLayout getCommentLayout() {
		CommentLayout layout = config.getCommentLayout();
		return layout == null ? null : new AutosaveCommentLayout(layout, this::autoSave);
	}

	@Override
	public Map<String, Object> valueMap() {
		return new ObservedMap<>(super.valueMap(), this::autoSave);
	}

	@Override
	public Map<String, String> commentMap() {
		return new ObservedMap<>(super.commentMap(), this::autoSave);
	}

	@Override
	public File getFile() {
		return config.getFile();
	}

	@Override
	public Path getNioPath() {
		return config.getNioPath();
	}

	@Override
	public void load() {
		config.load();
	}

	@Override
	public void close() {
		config.close();
	}

	@Override
	public <R> R bulkCommentedUpdate(Function<? super CommentedConfig, R> action) {
		R result = config.bulkCommentedUpdate(action);
		autoSave();
		return result;
	}

	@Override
	public <R> R bulkUpdate(Function<? super Config, R> action) {
		R result = CommentedFileConfig.super.bulkUpdate(action);
		autoSave();
		return result;
	}
}
