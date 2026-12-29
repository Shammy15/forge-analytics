package forge.screens.home;

import forge.Singletons;
import forge.gui.framework.EDocID;
import forge.gui.framework.FScreen;
import forge.gui.framework.ICDoc;

public enum CSubmenuAnalytics implements ICDoc {
    SINGLETON_INSTANCE;

    public static void open() {
        var control = Singletons.getControl();
        if (control.getCurrentScreen() == FScreen.HOME_SCREEN || control.setCurrentScreen(FScreen.HOME_SCREEN)) {
            CHomeUI.SINGLETON_INSTANCE.itemClick(EDocID.HOME_ANALYTICS);
        }
    }

    @Override public void register() {}
    @Override public void initialize() {}

    @Override
    public void update() {
        VSubmenuAnalytics.SINGLETON_INSTANCE.refreshDecks();
    }
}
