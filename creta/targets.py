"""Select firmware and product prefixes together, using the build SDK's maps."""
import json
from pathlib import Path


def targets(maps, required):
    by_firmware = {}
    for path in sorted(Path(maps).rglob("car.json")):
        car = json.loads(path.read_text())
        if car.get("status") not in ("mapped", "verified"):
            continue
        have = set()
        for app in car["apps"]:
            have.update(json.loads((path.parent / (app + ".json")).read_text()))
        have.difference_update(car.get("missing") or ())
        if not required <= have:
            continue
        fw = car["firmware"]
        products = car["products"]
        if not fw or not products or not all(p and p.endswith(".") for p in products):
            raise ValueError("Incomplete product information in " + str(path))
        by_firmware.setdefault(fw, set()).update(products)
    if not by_firmware:
        raise ValueError("No SDK map covers the ccNC hooks")
    return [{"firmware": fw, "product": sorted(products)}
            for fw, products in sorted(by_firmware.items())]
