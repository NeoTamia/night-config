package re.neotamia.nightconfig.serde.testkit.model;

/**
 * The default value providers of {@link MetadataModel} that live in another class than the model:
 * a {@code @SerdeDefault} with a {@code cls} looks its provider up here, as a static method.
 */
public final class MetadataDefaults {

    /** The default of {@link MetadataModel#motd}, read from a null value. */
    public static final String MOTD = "A null message";

    /** The default of {@link MetadataModel#level}, read from a missing key. */
    public static final int LEVEL = 50;

    /** The default of {@link MetadataModel#port}, read from an empty string. */
    public static final int PORT = 8080;

    /** The default of {@link MetadataModel#userName}, read from a missing key. */
    public static final String USER_NAME = "anonymous";

    private MetadataDefaults() {
    }

    static String motd() {
        return MOTD;
    }

    static int level() {
        return LEVEL;
    }

    static int port() {
        return PORT;
    }

    static String userName() {
        return USER_NAME;
    }
}
