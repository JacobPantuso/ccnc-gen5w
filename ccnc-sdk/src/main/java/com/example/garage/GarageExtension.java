package com.example.garage;

import dev.ccnc.sdk.CcncExtension;

/** What the garage app adds to ccNC: two widgets, two actions, a condition and two triggers. */
public final class GarageExtension extends CcncExtension {
    @Override protected void onList(Catalog c) {
        c.widget("door", "Garage Door")
                .widget("light", "Garage Light")
                .choiceAction("door", "Garage Door", "Open", "Close")
                .levelAction("light", "Garage Light", 0, 100, 10, 40, "%")
                .condition("open", "Garage Is Open", "Garage Is Closed")
                .trigger("opened", "Garage Opened")
                .trigger("closed", "Garage Closed");
    }

    @Override protected Widget onWidget(String id) {
        if (id.equals("door")) {
            boolean open = Garage.open(getContext());
            return new Widget().value(open ? "Open" : "Closed").on(open).onTap()
                    .button("open", "Open", open).button("close", "Close", !open);
        }
        if (id.equals("light")) {
            int light = Garage.light(getContext());
            return new Widget().value(light + "%").lines("Ceiling Light", null).progress(light);
        }
        return null;
    }

    @Override protected boolean onTap(String id, String button) {
        if (!id.equals("door")) return false;
        Garage.setOpen(getContext(), button == null ? !Garage.open(getContext()) : button.equals("open"));
        return true;
    }

    @Override protected boolean onAction(String id, int value) {
        if (id.equals("door")) Garage.setOpen(getContext(), value == 0);
        else if (id.equals("light")) Garage.setLight(getContext(), value);
        else return false;
        return true;
    }

    @Override protected Boolean onCondition(String id) { return id.equals("open") ? Garage.open(getContext()) : null; }
}
