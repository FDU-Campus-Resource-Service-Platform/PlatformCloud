"""离线检查单应用结构、生产代码跨模块引用和数据库迁移版本。"""
import re
import unittest
from collections import Counter
from pathlib import Path
from xml.etree import ElementTree


ROOT = Path(__file__).resolve().parents[2]
NS = {"m": "http://maven.apache.org/POM/4.0.0"}
MODULES = {
    "common", "bootstrap", "identity", "resource", "notification",
    "audit", "booking", "classroom", "maintenance",
}
REFERENCE = re.compile(r"\bcom\.oriole\.platform\.(\w+)\.(\w+)")
MIGRATION = re.compile(r"V(\d+)__.+\.sql")


class ModuleBoundariesTest(unittest.TestCase):
    def test_only_bootstrap_is_executable(self):
        root = ElementTree.parse(ROOT / "pom.xml")
        modules = root.findall("m:modules/m:module", NS)
        self.assertCountEqual([m.text for m in modules], ["platform-" + m for m in MODULES])
        for name in sorted(MODULES):
            folder = ROOT / ("platform-" + name)
            pom = ElementTree.parse(folder / "pom.xml")
            self.assertFalse(pom.findall("m:modules/m:module", NS), name)
            plugins = pom.findall("m:build/m:plugins/m:plugin/m:artifactId", NS)
            self.assertEqual("spring-boot-maven-plugin" in {p.text for p in plugins}, name == "bootstrap", name)
            applications = [
                f.name for f in (folder / "src/main/java").rglob("*.java")
                if "@SpringBootApplication" in f.read_text(encoding="utf-8")
            ]
            self.assertEqual(applications, ["PlatformApplication.java"] if name == "bootstrap" else [], name)

    def test_business_modules_consume_public_api_only(self):
        for name in sorted(MODULES):
            folder = ROOT / ("platform-" + name)
            pom = ElementTree.parse(folder / "pom.xml")
            deps = {dep.text.removeprefix("platform-") for dep in
                    pom.findall("m:dependencies/m:dependency/m:artifactId", NS) if dep.text.startswith("platform-")}
            self.assertNotIn("bootstrap", deps)
            if name == "common":
                self.assertFalse(deps)
            for file in (folder / "src/main/java").rglob("*.java"):
                source = file.read_text(encoding="utf-8")
                for other, part in REFERENCE.findall(source):
                    if other == name:
                        continue
                    self.assertIn(other, deps, f"{file} 缺少对 {other} 的直接依赖")
                    if other != "common":
                        self.assertEqual(part, "api", f"{file} 引用了 {other}.{part}")
                if file.name.endswith("Mapper.java"):
                    self.assertIn("@Mapper", source, str(file))

    def test_migration_versions_are_globally_unique(self):
        paths = list(ROOT.glob("platform-*/src/main/resources/db/migration/*.sql"))
        versions = []
        for path in paths:
            match = MIGRATION.fullmatch(path.name)
            self.assertIsNotNone(match, path.name)
            versions.append(int(match.group(1)))
        self.assertTrue(versions)
        self.assertEqual([v for v, n in Counter(versions).items() if n > 1], [])


if __name__ == "__main__":
    unittest.main()
