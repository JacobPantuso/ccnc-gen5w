package dev.ccnc.settings.sections;

import dev.ccnc.settings.api.Category;
import dev.ccnc.settings.api.Section;

/** HMG-API has no general USM command. Only the factory screen may edit those options. */
public final class VehicleSection extends Section {
    @Override public String classId() { return "com.android.vehiclesettings.VehicleSetting"; }
    @Override public int treeNode() { return 1013; }
    @Override public String icon() { return "set_ic_menu_vehicle"; }

    @Override public void build(Category c) {
        c.tab("Vehicle Settings", p -> {
            p.activity("Open Vehicle Settings", component("com.android.vehiclesettings", ".VehicleSetting"));
            if (dev.ccnc.common.Creta.is()) CretaAmbient.add(p);
        });
    }
}
