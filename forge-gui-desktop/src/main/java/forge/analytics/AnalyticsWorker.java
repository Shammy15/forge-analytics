package forge.analytics;

import forge.GuiDesktop;
import forge.gui.GuiBase;
import forge.model.FModel;

import java.io.File;
import java.nio.file.Path;

public final class AnalyticsWorker {
    private AnalyticsWorker() {}

    public static void main(String[] args) {
        System.exit(AnalyticsCommand.run(args, AnalyticsWorker::initializeForge));
    }

    public static void initializeForge(Path assets) {
        GuiBase.setUsingAppDirectory(Boolean.getBoolean("forge.analytics.isolatedProfile"));
        GuiBase.setInterface(new GuiDesktop() {
            @Override
            public String getAssetsDir() {
                return assets + File.separator;
            }
        });
        FModel.initialize(null, null);
    }
}
