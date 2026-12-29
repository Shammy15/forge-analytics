package forge.screens.home;

import forge.analytics.CommanderAnalyticsPanel;
import forge.gui.framework.DragCell;
import forge.gui.framework.DragTab;
import forge.gui.framework.EDocID;

import java.awt.BorderLayout;

public enum VSubmenuAnalytics implements IVSubmenu<CSubmenuAnalytics> {
    SINGLETON_INSTANCE;

    private final DragTab tab = new DragTab(getMenuTitle());
    private DragCell parent;
    private CommanderAnalyticsPanel panel;

    @Override public EMenuGroup getGroupEnum() { return EMenuGroup.ANALYTICS; }
    @Override public String getMenuTitle() { return getGroupEnum().getTitle(); }
    @Override public EDocID getItemEnum() { return EDocID.HOME_ANALYTICS; }
    @Override public EDocID getDocumentID() { return getItemEnum(); }
    @Override public DragTab getTabLabel() { return tab; }
    @Override public CSubmenuAnalytics getLayoutControl() { return CSubmenuAnalytics.SINGLETON_INSTANCE; }
    @Override public void setParentCell(DragCell cell) { parent = cell; }
    @Override public DragCell getParentCell() { return parent; }

    @Override
    public void populate() {
        if (panel == null) {
            panel = new CommanderAnalyticsPanel();
        }
        var display = VHomeUI.SINGLETON_INSTANCE.getPnlDisplay();
        display.removeAll();
        display.setLayout(new BorderLayout());
        display.add(panel);
        display.revalidate();
        display.repaint();
    }

    void refreshDecks() {
        panel.refreshDecks();
    }
}
