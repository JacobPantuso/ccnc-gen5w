"""Check firmware isolation and incomplete SDK maps without a local SDK."""
import json
from pathlib import Path
import sys
from tempfile import TemporaryDirectory

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
from targets import targets


with TemporaryDirectory() as tmp:
    def add(name, fw, status, missing=()):
        folder = Path(tmp) / name
        folder.mkdir()
        (folder / "car.json").write_text(json.dumps(dict(
            products=[name + ".IND."], firmware=fw, status=status,
            apps=["ui"], missing=missing)))
        (folder / "ui.json").write_text(json.dumps({"init": {}, "helper": {}}))

    add("A", "260902", "verified")
    add("B", "260430", "mapped")
    add("C", "260902", "probed")
    add("D", "260902", "mapped", ["helper"])
    assert targets(tmp, {"init", "helper"}) == [
        {"firmware": "260430", "product": ["B.IND."]},
        {"firmware": "260902", "product": ["A.IND."]}]
    try:
        targets(tmp, {"absent"})
    except ValueError:
        pass
    else:
        raise AssertionError("empty system would accept all products")
print("PASS mapped firmware selection")
