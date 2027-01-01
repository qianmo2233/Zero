"""Package the standalone HelloZero sample with a reproducible file order and timestamps."""

from pathlib import Path
import xml.etree.ElementTree as ET
from zipfile import ZIP_DEFLATED, ZipFile, ZipInfo

ROOT = Path(__file__).resolve().parents[1]
FILES = {
    "pom.xml",
    "src/main/resources/plugin.yml",
    "src/main/resources/messages/en.yml",
    "src/main/java/com/example/hellozero/HelloZero.java",
    "src/main/java/com/example/hellozero/HelloCommand.java",
}


def main():
    project = ROOT / "examples/hello-zero"
    files = {name: (project / name).read_text(encoding="utf-8") for name in FILES}
    ns = "{http://maven.apache.org/POM/4.0.0}"
    version = ET.parse(ROOT / "pom.xml").findtext(ns + "version")
    pom = ET.fromstring(files["pom.xml"])
    dependency = pom.find(f"{ns}dependencies/{ns}dependency[{ns}artifactId='zero-paper']")
    if dependency is None or dependency.findtext(ns + "version") != version:
        raise SystemExit(f"Update examples/hello-zero/pom.xml to use zero-paper {version}")

    files["src/main/resources/META-INF/LICENSE-zero"] = (
        ROOT / "LICENSE"
    ).read_text(encoding="utf-8")
    output = ROOT / "target/hello-zero.zip"
    output.parent.mkdir(exist_ok=True)
    with ZipFile(output, "w") as archive:
        for name, content in sorted(files.items()):
            entry = ZipInfo("hello-zero/" + name)
            entry.external_attr = 0o100644 << 16
            archive.writestr(entry, content.encode("utf-8"), compress_type=ZIP_DEFLATED)
    print(f"Created {output} for Zero {version}")


if __name__ == "__main__":
    main()
