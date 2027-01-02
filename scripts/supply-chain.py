#!/usr/bin/env python3
"""Generate a CycloneDX SBOM for the resolved Maven graph and scan it against OSV.

The script reads ``*/target/dependencies.txt`` files produced by
``./mvnw -B -ntp -DskipTests package dependency:list -DincludeScope=test -DoutputFile=target/dependencies.txt``.
It emits ``target/sbom/zero-sbom.cdx.json`` and, with ``--scan``, queries the public OSV API
(https://api.osv.dev) for every resolved Maven artifact. No third-party Python packages are used.
"""

from __future__ import annotations

import argparse
import json
import os
import re
import sys
import time
import urllib.error
import urllib.request
import uuid
import xml.etree.ElementTree as ET
from datetime import datetime, timezone
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
POM_NS = "{http://maven.apache.org/POM/4.0.0}"
OSV_BATCH_URL = "https://api.osv.dev/v1/querybatch"

DEPENDENCY_FILES = (
    "zero-kernel/target/dependencies.txt",
    "zero-api/target/dependencies.txt",
    "zero-data/target/dependencies.txt",
    "zero-database/target/dependencies.txt",
    "zero-ultraft/target/dependencies.txt",
    "zero-particle/target/dependencies.txt",
    "zero-bukkit/target/dependencies.txt",
    "zero-bootstrap/target/dependencies.txt",
    "zero-paper-platform/target/dependencies.txt",
    "zero-distribution/zero-paper/target/dependencies.txt",
    "zero-qa/target/dependencies.txt",
)


def parse_args() -> argparse.Namespace:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument(
        "--out",
        default=str(ROOT / "target/sbom/zero-sbom.cdx.json"),
        help="CycloneDX JSON output path",
    )
    parser.add_argument(
        "--scan",
        action="store_true",
        help="query OSV for every resolved artifact and fail on vulnerabilities",
    )
    parser.add_argument(
        "--offline",
        action="store_true",
        help="skip the OSV scan even when --scan is set",
    )
    parser.add_argument(
        "--deps-dir",
        help="directory with dependency list files instead of the default per-module targets",
    )
    return parser.parse_args()


def project_version() -> str:
    tree = ET.parse(ROOT / "pom.xml")
    return tree.getroot().findtext(f"{POM_NS}version", "").strip()


def dependency_files(deps_dir: str | None) -> list[Path]:
    if deps_dir:
        return sorted(Path(deps_dir).glob("*.txt"))
    return [ROOT / relative for relative in DEPENDENCY_FILES if (ROOT / relative).is_file()]


def parse_dependency_list(path: Path) -> list[dict[str, str]]:
    entries: list[dict[str, str]] = []
    for line in path.read_text(encoding="utf-8").splitlines():
        if " -- " not in line:
            continue
        coordinates = line.split(" -- ", 1)[0].strip()
        parts = coordinates.split(":")
        if len(parts) == 5:
            group, artifact, packaging, version, scope = parts
            classifier = ""
        elif len(parts) == 6:
            group, artifact, packaging, classifier, version, scope = parts
        else:
            continue
        if not group or not artifact or not version:
            continue
        entries.append(
            {
                "group": group,
                "artifact": artifact,
                "version": version,
                "scope": scope,
                "type": packaging,
                "classifier": classifier,
                "source": path.relative_to(ROOT).as_posix() if path.is_relative_to(ROOT) else path.as_posix(),
            }
        )
    return entries


def root_properties() -> dict[str, str]:
    tree = ET.parse(ROOT / "pom.xml")
    properties = tree.getroot().find(f"{POM_NS}properties")
    if properties is None:
        return {}
    return {child.tag.removeprefix(POM_NS): (child.text or "").strip() for child in properties}


def substitute(value: str, properties: dict[str, str]) -> str:
    return re.sub(r"\$\{([^}]+)\}", lambda match: properties.get(match.group(1), match.group(0)), value)


def build_plugin_components() -> list[dict[str, str]]:
    properties = root_properties()
    tree = ET.parse(ROOT / "pom.xml")
    plugins = tree.getroot().find(f"{POM_NS}build/{POM_NS}pluginManagement/{POM_NS}plugins")
    components: list[dict[str, str]] = []
    if plugins is None:
        return components
    for plugin in plugins.findall(f"{POM_NS}plugin"):
        group = plugin.findtext(f"{POM_NS}groupId", "org.apache.maven.plugins").strip()
        artifact = plugin.findtext(f"{POM_NS}artifactId", "").strip()
        version = substitute(plugin.findtext(f"{POM_NS}version", "").strip(), properties)
        if not artifact or not version or "${" in version:
            continue
        components.append(
            {
                "group": group,
                "artifact": artifact,
                "version": version,
                "scope": "build",
                "type": "maven-plugin",
                "classifier": "",
                "source": "root pom pluginManagement",
            }
        )
    return components


def main() -> int:
    args = parse_args()
    version = project_version()
    files = dependency_files(args.deps_dir)
    if not files:
        print(
            "No dependency list files found. Run:\n"
            "  ./mvnw -B -ntp -DskipTests package dependency:list -DincludeScope=test"
            " -DoutputFile=target/dependencies.txt",
            file=sys.stderr,
        )
        return 1

    resolved: dict[tuple[str, str, str], dict[str, str]] = {}
    for path in files:
        for entry in parse_dependency_list(path):
            key = (entry["group"], entry["artifact"], entry["version"])
            existing = resolved.get(key)
            if existing is None:
                resolved[key] = entry
            else:
                scopes = sorted(set(existing["scope"].split(",") + entry["scope"].split(",")))
                existing["scope"] = ",".join(scopes)
                existing["source"] = f"{existing['source']},{entry['source']}"

    for entry in resolved.values():
        if any(token in entry["version"] for token in ("[", "(", ")", "LATEST", "RELEASE")):
            print(
                f"Unpinned dependency version: {entry['group']}:{entry['artifact']}:{entry['version']}",
                file=sys.stderr,
            )
            return 1

    plugins = build_plugin_components()
    components: list[dict[str, object]] = []
    refs: set[str] = set()
    for entry in sorted(resolved.values(), key=lambda item: (item["group"], item["artifact"], item["version"])):
        purl = f"pkg:maven/{entry['group']}/{entry['artifact']}@{entry['version']}"
        if purl in refs:
            continue
        refs.add(purl)
        scope = "required" if {"compile", "runtime"} & set(entry["scope"].split(",")) else "optional"
        component: dict[str, object] = {
            "type": "library",
            "bom-ref": purl,
            "group": entry["group"],
            "name": entry["artifact"],
            "version": entry["version"],
            "purl": purl,
            "scope": scope,
            "properties": [
                {"name": "zero:mavenScope", "value": entry["scope"]},
                {"name": "zero:resolvedIn", "value": entry["source"]},
            ],
        }
        if entry["classifier"]:
            component["properties"].append({"name": "zero:classifier", "value": entry["classifier"]})
        components.append(component)

    for entry in plugins:
        purl = f"pkg:maven/{entry['group']}/{entry['artifact']}@{entry['version']}"
        if purl in refs:
            continue
        refs.add(purl)
        components.append(
            {
                "type": "application",
                "bom-ref": purl,
                "group": entry["group"],
                "name": entry["artifact"],
                "version": entry["version"],
                "purl": purl,
                "properties": [
                    {"name": "zero:kind", "value": "maven-plugin"},
                    {"name": "zero:mavenScope", "value": "build"},
                ],
            }
        )

    serial = uuid.uuid5(uuid.NAMESPACE_URL, f"https://github.com/qianmo2233/Zero@{version}")
    epoch = os.environ.get("SOURCE_DATE_EPOCH")
    timestamp = (
        datetime.fromtimestamp(int(epoch), tz=timezone.utc)
        if epoch and epoch.isdigit()
        else datetime.now(timezone.utc)
    )
    sbom = {
        "bomFormat": "CycloneDX",
        "specVersion": "1.5",
        "serialNumber": f"urn:uuid:{serial}",
        "version": 1,
        "metadata": {
            "timestamp": timestamp.strftime("%Y-%m-%dT%H:%M:%SZ"),
            "tools": {"components": [{"type": "application", "name": "zero-supply-chain", "version": "1"}]},
            "component": {
                "type": "application",
                "bom-ref": f"pkg:maven/dev.akinova/zero-paper@{version}",
                "group": "dev.akinova",
                "name": "zero-paper",
                "version": version,
                "purl": f"pkg:maven/dev.akinova/zero-paper@{version}",
            },
        },
        "components": components,
        "dependencies": [
            {
                "ref": f"pkg:maven/dev.akinova/zero-paper@{version}",
                "dependsOn": sorted(component["bom-ref"] for component in components),
            }
        ],
    }
    output = Path(args.out)
    output.parent.mkdir(parents=True, exist_ok=True)
    output.write_text(json.dumps(sbom, indent=2, sort_keys=False) + "\n", encoding="utf-8")
    print(
        f"Wrote {output.relative_to(ROOT) if output.is_relative_to(ROOT) else output}:"
        f" {len(components)} components from {len(files)} dependency lists"
    )

    if not args.scan or args.offline:
        if args.scan and args.offline:
            print("OSV scan skipped (--offline)")
        return 0
    return scan_osv(sorted(resolved.values(), key=lambda item: (item["group"], item["artifact"], item["version"])))


def scan_osv(entries: list[dict[str, str]]) -> int:
    queries = [
        {
            "package": {"ecosystem": "Maven", "name": f"{entry['group']}:{entry['artifact']}"},
            "version": entry["version"],
        }
        for entry in entries
    ]
    scopes_by_coordinate: dict[str, set[str]] = {}
    for entry in entries:
        coordinate = f"{entry['group']}:{entry['artifact']}@{entry['version']}"
        scopes_by_coordinate.setdefault(coordinate, set()).update(
            scope for scope in entry["scope"].split(",") if scope
        )
    findings: list[tuple[str, str, bool]] = []
    details: dict[str, dict] = {}
    batch_size = 400
    for start in range(0, len(queries), batch_size):
        chunk = queries[start : start + batch_size]
        response = post_json(OSV_BATCH_URL, {"queries": chunk})
        results = response.get("results", [])
        if len(results) != len(chunk):
            print("OSV returned an unexpected number of results", file=sys.stderr)
            return 1
        for query, result in zip(chunk, results):
            coordinate = f"{query['package']['name']}@{query['version']}"
            for vulnerability in result.get("vulns", []):
                identifier = vulnerability.get("id", "?")
                aliases = ", ".join(vulnerability.get("aliases", []))
                summary = vulnerability.get("summary", "").strip()
                detail = details.get(identifier)
                if detail is None:
                    detail = fetch_vulnerability(identifier)
                    details[identifier] = detail
                severity = severity_of(detail)
                scopes = sorted(scopes_by_coordinate.get(coordinate, set()))
                runtime_affecting = bool({"compile", "runtime"} & set(scopes))
                blocking = runtime_affecting and severity in ("HIGH", "CRITICAL")
                findings.append(
                    (
                        coordinate,
                        f"{identifier}{f' ({aliases})' if aliases else ''}"
                        f" [{severity}; scopes={','.join(scopes) or 'build'};"
                        f" {'BLOCKING' if blocking else 'advisory'}]: {summary}",
                        blocking,
                    )
                )
    report = {
        "scannedAt": datetime.now(timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ"),
        "ecosystem": "Maven",
        "queried": len(queries),
        "policy": "fail on HIGH/CRITICAL findings that affect compile/runtime dependencies;"
        " provided (server-supplied) and build-plugin findings are advisory",
        "findings": [
            {"coordinate": coordinate, "vulnerability": detail, "blocking": blocking}
            for coordinate, detail, blocking in findings
        ],
    }
    report_path = ROOT / "target/sbom/osv-report.json"
    report_path.parent.mkdir(parents=True, exist_ok=True)
    report_path.write_text(json.dumps(report, indent=2) + "\n", encoding="utf-8")
    blocking = [finding for finding in findings if finding[2]]
    if findings:
        print(
            f"OSV reported {len(findings)} vulnerability finding(s), {len(blocking)} blocking:",
            file=sys.stderr,
        )
        for coordinate, detail, is_blocking in findings:
            print(f"  {'BLOCKING ' if is_blocking else 'advisory '}{coordinate} -> {detail}", file=sys.stderr)
    if blocking:
        return 1
    print(
        f"OSV scan passed: {len(queries)} Maven artifacts queried,"
        f" {len(findings)} advisory finding(s), no blocking findings"
    )
    return 0


def fetch_vulnerability(identifier: str) -> dict:
    url = f"https://api.osv.dev/v1/vulns/{identifier}"
    last_error: Exception | None = None
    for attempt in range(1, 4):
        try:
            request = urllib.request.Request(url, headers={"User-Agent": "zero-supply-chain/1"})
            with urllib.request.urlopen(request, timeout=30) as response:
                return json.loads(response.read().decode("utf-8"))
        except (urllib.error.URLError, TimeoutError, json.JSONDecodeError) as error:
            last_error = error
            if attempt < 3:
                time.sleep(attempt)
    print(f"Could not fetch OSV details for {identifier} ({last_error}); treating severity as UNKNOWN", file=sys.stderr)
    return {}


def severity_of(detail: dict) -> str:
    severity = str(detail.get("database_specific", {}).get("severity", "")).upper()
    if severity in ("LOW", "MODERATE", "MEDIUM", "HIGH", "CRITICAL"):
        return "MODERATE" if severity == "MEDIUM" else severity
    vector = ""
    for entry in detail.get("severity", []):
        if entry.get("type", "").startswith("CVSS"):
            vector = entry.get("score", "")
            break
    if vector.startswith("CVSS:4.0/"):
        # CVSS 4.0 base score is not trivially derived here; map explicit impact flags.
        if "VC:H" in vector or "VI:H" in vector or "VA:H" in vector:
            return "HIGH"
        if "VC:L" in vector or "VI:L" in vector or "VA:L" in vector:
            return "LOW"
    if vector.startswith("CVSS:3"):
        parts = dict(item.split(":", 1) for item in vector.split("/")[1:] if ":" in item)
        impacts = [parts.get(key, "N") for key in ("C", "I", "A")]
        if "H" in impacts:
            return "HIGH"
        if "L" in impacts:
            return "LOW"
    return "UNKNOWN"


def post_json(url: str, payload: dict) -> dict:
    data = json.dumps(payload).encode("utf-8")
    last_error: Exception | None = None
    for attempt in range(1, 4):
        request = urllib.request.Request(
            url,
            data=data,
            headers={"Content-Type": "application/json", "User-Agent": "zero-supply-chain/1"},
            method="POST",
        )
        try:
            with urllib.request.urlopen(request, timeout=60) as response:
                return json.loads(response.read().decode("utf-8"))
        except (urllib.error.URLError, TimeoutError, json.JSONDecodeError) as error:
            last_error = error
            if attempt < 3:
                time.sleep(attempt * 2)
    raise SystemExit(f"OSV API request failed after 3 attempts: {last_error}")


if __name__ == "__main__":
    sys.exit(main())
