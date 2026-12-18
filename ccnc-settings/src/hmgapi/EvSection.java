package dev.ccnc.settings.sections;

import dev.ccnc.settings.api.Category;
import dev.ccnc.settings.api.Section;

public final class EvSection extends Section {
    @Override public String classId() { return "com.android.settings.ev"; }
    @Override public String icon() { return "set_ic_menu_electric_vehicle"; }
    @Override public void build(Category c) { CretaEv.build(c); }
}
