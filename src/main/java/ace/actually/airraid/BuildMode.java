package ace.actually.airraid;

import net.fabricmc.loader.api.FabricLoader;

public final class BuildMode {
    private BuildMode() {}

    public static boolean isDev() {
        return FabricLoader.getInstance()
                .getModContainer("hyperraid")
                .map(container -> container.getMetadata().getVersion().getFriendlyString().endsWith("-dev"))
                .orElse(false);
    }
}