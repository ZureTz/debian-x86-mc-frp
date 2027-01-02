package eu.pb4.graves.config;

public class Config {
    public Placement placement;

    public static class Placement {
        public int maxPlacementDistance;
        public boolean replaceAnyBlock;
    }
}
