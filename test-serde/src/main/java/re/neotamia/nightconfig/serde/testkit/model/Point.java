package re.neotamia.nightconfig.serde.testkit.model;

/**
 * A record: both engines build it through its canonical constructor.
 *
 * @param x the abscissa
 * @param y the ordinate
 */
public record Point(int x, int y) {

    /**
     * @return an instance whose values all differ from the ones of the canonical constructor
     */
    public static Point filled() {
        return new Point(3, -7);
    }
}
