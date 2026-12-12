package re.neotamia.nightconfig.core.io;

import java.io.IOException;
import java.lang.reflect.UndeclaredThrowableException;
import java.net.URI;
import java.nio.channels.FileChannel;
import java.nio.channels.SeekableByteChannel;
import java.nio.file.AccessMode;
import java.nio.file.CopyOption;
import java.nio.file.DirectoryStream;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.FileStore;
import java.nio.file.FileSystem;
import java.nio.file.FileSystems;
import java.nio.file.LinkOption;
import java.nio.file.OpenOption;
import java.nio.file.Path;
import java.nio.file.PathMatcher;
import java.nio.file.ProviderMismatchException;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.nio.file.WatchEvent;
import java.nio.file.WatchKey;
import java.nio.file.WatchService;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.FileAttribute;
import java.nio.file.attribute.FileAttributeView;
import java.nio.file.attribute.FileTime;
import java.nio.file.attribute.GroupPrincipal;
import java.nio.file.attribute.PosixFileAttributeView;
import java.nio.file.attribute.PosixFileAttributes;
import java.nio.file.attribute.PosixFilePermission;
import java.nio.file.attribute.UserPrincipal;
import java.nio.file.attribute.UserPrincipalLookupService;
import java.nio.file.spi.FileSystemProvider;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * A file system over the default one, which can be told to fail or to lack a feature, so that the paths of
 * {@link IoUtils#replaceAtomically(Path, IoUtils.IoConsumer)} that no real file system reaches in a test can be
 * checked. Its paths wrap default paths: {@link #wrap(Path)} gives one, {@link #real(Path)} gives it back.
 * Everything that is not configured is delegated to the default file system.
 */
final class FaultyFileSystem extends FileSystem {
	/** A gid that the process cannot give: {@link #otherGroupOf} reports it with the {@code unix} view. */
	static final Integer OTHER_GID = Integer.MAX_VALUE - 1;
	/** A group that the process cannot give: {@link #otherGroupOf} reports it with the {@code posix} view. */
	static final GroupPrincipal OTHER_GROUP = () -> "faulty-other-group";

	/** A change of group, recorded instead of being applied when the group is {@link #OTHER_GID}/{@link #OTHER_GROUP}. */
	record GroupChange(Path path, String attribute, Object group) {}

	private final FileSystem delegate = FileSystems.getDefault();
	private final Provider provider = new Provider();

	/**
	 * The attribute views that the file system claims to support; all those of the default one if null. This only
	 * changes {@link #supportedFileAttributeViews()}: the provider still serves the attributes of every view of the
	 * default file system (such as {@code unix:gid}), so code that checks the supported views before using one
	 * behaves as on a file system without it.
	 */
	Set<String> views;
	/** False: {@code FileChannel.open} is not supported (only {@code newByteChannel}). */
	boolean fileChannels = true;
	/** How many {@code CREATE_NEW} opens fail with {@link FileAlreadyExistsException} before one works. */
	int collisions;
	/** Thrown by a move with {@code ATOMIC_MOVE}, if not null. */
	Exception moveFault;
	/** Thrown when the group of a file is changed, if not null. */
	Exception setGroupFault;
	/** Thrown when the POSIX permissions of a file are changed, if not null. */
	Exception setPermissionsFault;
	/** A real path whose group is reported as {@link #OTHER_GID} or {@link #OTHER_GROUP}, if not null. */
	Path otherGroupOf;

	/** The real paths opened with {@code CREATE_NEW}, including those that failed. */
	final List<Path> createdNew = new ArrayList<>();
	/** The group changes that were asked. */
	final List<GroupChange> groupChanges = new ArrayList<>();

	/** Gives the path of this file system for a real path. */
	Path wrap(Path real) {
		return (real == null) ? null : new FaultyPath(real);
	}

	/** Gives the real path behind a path of this file system. */
	static Path real(Path path) {
		if (path == null) {
			return null;
		}
		if (!(path instanceof FaultyPath faulty)) {
			throw new ProviderMismatchException(path.toString());
		}
		return faulty.real;
	}

	/** Throws a configured fault: an {@code IOException} or a {@code RuntimeException} as is, another one wrapped. */
	private static void raise(Exception e) throws IOException {
		if (e instanceof IOException io) {
			throw io;
		}
		if (e instanceof RuntimeException re) {
			throw re;
		}
		throw new UndeclaredThrowableException(e);
	}

	/**
	 * Records a change of group and throws {@link #setGroupFault} if set.
	 *
	 * @return false if the change must not be applied, because only this file system knows the group
	 */
	private boolean changeGroup(Path real, String attribute, Object group) throws IOException {
		groupChanges.add(new GroupChange(real, attribute, group));
		if (setGroupFault != null) {
			raise(setGroupFault);
		}
		return !OTHER_GID.equals(group) && OTHER_GROUP != group;
	}

	@Override
	public FileSystemProvider provider() {
		return provider;
	}

	@Override
	public void close() {
		throw new UnsupportedOperationException();
	}

	@Override
	public boolean isOpen() {
		return true;
	}

	@Override
	public boolean isReadOnly() {
		return false;
	}

	@Override
	public String getSeparator() {
		return delegate.getSeparator();
	}

	@Override
	public Iterable<Path> getRootDirectories() {
		List<Path> roots = new ArrayList<>();
		delegate.getRootDirectories().forEach(root -> roots.add(wrap(root)));
		return roots;
	}

	@Override
	public Iterable<FileStore> getFileStores() {
		return delegate.getFileStores();
	}

	@Override
	public Set<String> supportedFileAttributeViews() {
		return (views == null) ? delegate.supportedFileAttributeViews() : views;
	}

	@Override
	public Path getPath(String first, String... more) {
		return wrap(delegate.getPath(first, more));
	}

	@Override
	public PathMatcher getPathMatcher(String syntaxAndPattern) {
		PathMatcher matcher = delegate.getPathMatcher(syntaxAndPattern);
		return path -> matcher.matches(real(path));
	}

	@Override
	public UserPrincipalLookupService getUserPrincipalLookupService() {
		return delegate.getUserPrincipalLookupService();
	}

	@Override
	public WatchService newWatchService() {
		throw new UnsupportedOperationException();
	}

	/** A path of the faulty file system: a real path, whose operations go through the faulty provider. */
	private final class FaultyPath implements Path {
		final Path real;

		FaultyPath(Path real) {
			this.real = real;
		}

		@Override
		public FileSystem getFileSystem() {
			return FaultyFileSystem.this;
		}

		@Override
		public boolean isAbsolute() {
			return real.isAbsolute();
		}

		@Override
		public Path getRoot() {
			return wrap(real.getRoot());
		}

		@Override
		public Path getFileName() {
			return wrap(real.getFileName());
		}

		@Override
		public Path getParent() {
			return wrap(real.getParent());
		}

		@Override
		public int getNameCount() {
			return real.getNameCount();
		}

		@Override
		public Path getName(int index) {
			return wrap(real.getName(index));
		}

		@Override
		public Path subpath(int beginIndex, int endIndex) {
			return wrap(real.subpath(beginIndex, endIndex));
		}

		@Override
		public boolean startsWith(Path other) {
			return real.startsWith(real(other));
		}

		@Override
		public boolean endsWith(Path other) {
			return real.endsWith(real(other));
		}

		@Override
		public Path normalize() {
			return wrap(real.normalize());
		}

		@Override
		public Path resolve(Path other) {
			return wrap(real.resolve(real(other)));
		}

		@Override
		public Path relativize(Path other) {
			return wrap(real.relativize(real(other)));
		}

		@Override
		public URI toUri() {
			return real.toUri();
		}

		@Override
		public Path toAbsolutePath() {
			return wrap(real.toAbsolutePath());
		}

		@Override
		public Path toRealPath(LinkOption... options) throws IOException {
			return wrap(real.toRealPath(options));
		}

		@Override
		public WatchKey register(WatchService watcher, WatchEvent.Kind<?>[] events, WatchEvent.Modifier... modifiers) {
			throw new UnsupportedOperationException();
		}

		@Override
		public int compareTo(Path other) {
			return real.compareTo(real(other));
		}

		@Override
		public boolean equals(Object other) {
			return other instanceof FaultyPath path && path.getFileSystem() == getFileSystem() && real.equals(path.real);
		}

		@Override
		public int hashCode() {
			return real.hashCode();
		}

		@Override
		public String toString() {
			return real.toString();
		}
	}

	/** Delegates to the default provider, except for the configured faults. */
	private final class Provider extends FileSystemProvider {
		private final FileSystemProvider delegate = FaultyFileSystem.this.delegate.provider();

		@Override
		public String getScheme() {
			return "faulty";
		}

		@Override
		public FileSystem newFileSystem(URI uri, Map<String, ?> env) {
			throw new UnsupportedOperationException();
		}

		@Override
		public FileSystem getFileSystem(URI uri) {
			throw new UnsupportedOperationException();
		}

		@Override
		public Path getPath(URI uri) {
			throw new UnsupportedOperationException();
		}

		private void beforeOpen(Path real, Set<? extends OpenOption> options) throws IOException {
			if (options.contains(StandardOpenOption.CREATE_NEW)) {
				createdNew.add(real);
				if (collisions > 0) {
					collisions--;
					throw new FileAlreadyExistsException(real.toString());
				}
			}
		}

		@Override
		public SeekableByteChannel newByteChannel(Path path, Set<? extends OpenOption> options, FileAttribute<?>... attrs)
				throws IOException {
			beforeOpen(real(path), options);
			return delegate.newByteChannel(real(path), options, attrs);
		}

		@Override
		public FileChannel newFileChannel(Path path, Set<? extends OpenOption> options, FileAttribute<?>... attrs)
				throws IOException {
			if (!fileChannels) {
				throw new UnsupportedOperationException("no FileChannel on this file system");
			}
			beforeOpen(real(path), options);
			return delegate.newFileChannel(real(path), options, attrs);
		}

		@Override
		public DirectoryStream<Path> newDirectoryStream(Path dir, DirectoryStream.Filter<? super Path> filter)
				throws IOException {
			DirectoryStream<Path> stream = delegate.newDirectoryStream(real(dir), p -> filter.accept(wrap(p)));
			return new DirectoryStream<>() {
				@Override
				public Iterator<Path> iterator() {
					Iterator<Path> it = stream.iterator();
					return new Iterator<>() {
						@Override
						public boolean hasNext() {
							return it.hasNext();
						}

						@Override
						public Path next() {
							return wrap(it.next());
						}
					};
				}

				@Override
				public void close() throws IOException {
					stream.close();
				}
			};
		}

		@Override
		public void createDirectory(Path dir, FileAttribute<?>... attrs) throws IOException {
			delegate.createDirectory(real(dir), attrs);
		}

		@Override
		public void createSymbolicLink(Path link, Path target, FileAttribute<?>... attrs) throws IOException {
			delegate.createSymbolicLink(real(link), real(target), attrs);
		}

		@Override
		public Path readSymbolicLink(Path link) throws IOException {
			return wrap(delegate.readSymbolicLink(real(link)));
		}

		@Override
		public void delete(Path path) throws IOException {
			delegate.delete(real(path));
		}

		@Override
		public boolean deleteIfExists(Path path) throws IOException {
			return delegate.deleteIfExists(real(path));
		}

		@Override
		public void copy(Path source, Path target, CopyOption... options) throws IOException {
			delegate.copy(real(source), real(target), options);
		}

		@Override
		public void move(Path source, Path target, CopyOption... options) throws IOException {
			if (moveFault != null && Arrays.asList(options).contains(StandardCopyOption.ATOMIC_MOVE)) {
				raise(moveFault);
			}
			delegate.move(real(source), real(target), options);
		}

		@Override
		public boolean isSameFile(Path path, Path path2) throws IOException {
			return delegate.isSameFile(real(path), real(path2));
		}

		@Override
		public boolean isHidden(Path path) throws IOException {
			return delegate.isHidden(real(path));
		}

		@Override
		public FileStore getFileStore(Path path) throws IOException {
			return delegate.getFileStore(real(path));
		}

		@Override
		public void checkAccess(Path path, AccessMode... modes) throws IOException {
			delegate.checkAccess(real(path), modes);
		}

		@Override
		@SuppressWarnings("unchecked")
		public <V extends FileAttributeView> V getFileAttributeView(Path path, Class<V> type, LinkOption... options) {
			V view = delegate.getFileAttributeView(real(path), type, options);
			if (view instanceof PosixFileAttributeView posix && type == PosixFileAttributeView.class) {
				return (V)new FaultyPosixView(real(path), posix);
			}
			return view;
		}

		@Override
		@SuppressWarnings("unchecked")
		public <A extends BasicFileAttributes> A readAttributes(Path path, Class<A> type, LinkOption... options)
				throws IOException {
			A attributes = delegate.readAttributes(real(path), type, options);
			if (type == PosixFileAttributes.class && real(path).equals(otherGroupOf)) {
				PosixFileAttributes posix = (PosixFileAttributes)attributes;
				return (A)new OtherGroupAttributes(posix);
			}
			return attributes;
		}

		@Override
		public Map<String, Object> readAttributes(Path path, String attributes, LinkOption... options)
				throws IOException {
			Map<String, Object> map = new HashMap<>(delegate.readAttributes(real(path), attributes, options));
			if (real(path).equals(otherGroupOf)) {
				if (map.containsKey("gid")) {
					map.put("gid", OTHER_GID);
				}
				if (map.containsKey("group")) {
					map.put("group", OTHER_GROUP);
				}
			}
			return map;
		}

		@Override
		public void setAttribute(Path path, String attribute, Object value, LinkOption... options)
				throws IOException {
			if ((attribute.equals("unix:gid") || attribute.equals("posix:group"))
					&& !changeGroup(real(path), attribute, value)) {
				return;
			}
			if (attribute.equals("posix:permissions") && setPermissionsFault != null) {
				raise(setPermissionsFault);
			}
			delegate.setAttribute(real(path), attribute, value, options);
		}
	}

	/** Applies the faults of the permissions and of the group, like {@link Provider#setAttribute}. */
	private final class FaultyPosixView implements PosixFileAttributeView {
		private final Path real;
		private final PosixFileAttributeView view;

		FaultyPosixView(Path real, PosixFileAttributeView view) {
			this.real = real;
			this.view = view;
		}

		@Override
		public String name() {
			return view.name();
		}

		@Override
		public PosixFileAttributes readAttributes() throws IOException {
			return view.readAttributes();
		}

		@Override
		public void setTimes(FileTime lastModifiedTime, FileTime lastAccessTime, FileTime createTime)
				throws IOException {
			view.setTimes(lastModifiedTime, lastAccessTime, createTime);
		}

		@Override
		public void setPermissions(Set<PosixFilePermission> perms) throws IOException {
			if (setPermissionsFault != null) {
				raise(setPermissionsFault);
			}
			view.setPermissions(perms);
		}

		@Override
		public void setGroup(GroupPrincipal group) throws IOException {
			if (changeGroup(real, "posix:group", group)) {
				view.setGroup(group);
			}
		}

		@Override
		public UserPrincipal getOwner() throws IOException {
			return view.getOwner();
		}

		@Override
		public void setOwner(UserPrincipal owner) throws IOException {
			view.setOwner(owner);
		}
	}

	/** The attributes of a file, with {@link #OTHER_GROUP} as its group. */
	private record OtherGroupAttributes(PosixFileAttributes attributes) implements PosixFileAttributes {
		@Override
		public UserPrincipal owner() {
			return attributes.owner();
		}

		@Override
		public GroupPrincipal group() {
			return OTHER_GROUP;
		}

		@Override
		public Set<PosixFilePermission> permissions() {
			return attributes.permissions();
		}

		@Override
		public FileTime lastModifiedTime() {
			return attributes.lastModifiedTime();
		}

		@Override
		public FileTime lastAccessTime() {
			return attributes.lastAccessTime();
		}

		@Override
		public FileTime creationTime() {
			return attributes.creationTime();
		}

		@Override
		public boolean isRegularFile() {
			return attributes.isRegularFile();
		}

		@Override
		public boolean isDirectory() {
			return attributes.isDirectory();
		}

		@Override
		public boolean isSymbolicLink() {
			return attributes.isSymbolicLink();
		}

		@Override
		public boolean isOther() {
			return attributes.isOther();
		}

		@Override
		public long size() {
			return attributes.size();
		}

		@Override
		public Object fileKey() {
			return attributes.fileKey();
		}
	}
}
