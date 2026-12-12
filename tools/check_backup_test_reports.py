#!/usr/bin/env python3
"""Require backup/font coverage in the regression workflow's JUnit reports."""
from pathlib import Path
import xml.etree.ElementTree as ET


def check_reports(unit_root: Path, android_root: Path) -> None:
    required = {
        "com.cardputer.cardulator.FontFileFormatTest": 4,
        "com.cardputer.cardulator.FontLibraryBackupTest": 6,
        "com.cardputer.cardulator.CalculatorStateCodecTest": 4,
    }
    cases = []
    for root in (unit_root, android_root):
        reports = list(root.rglob("TEST-*.xml"))
        assert reports, f"Missing JUnit reports: {root}"
        for report in reports:
            cases.extend(ET.parse(report).getroot().iter("testcase"))
    for class_name, minimum in required.items():
        selected = [case for case in cases if case.get("classname") == class_name]
        assert len(selected) >= minimum, f"Missing tests for {class_name}: {len(selected)}/{minimum}"
        assert all(len(case) == 0 or not any(
            child.tag in ("failure", "error", "skipped") for child in case
        ) for case in selected), f"Failed or skipped suite: {class_name}"
    integration = [case for case in cases if
                   case.get("classname") == "com.cardputer.cardulator.AndroidRegressionTest" and
                   case.get("name") == "fullBackupRestoresFontCollectionFunctionsAndHistory"]
    assert integration, "Full backup Android round-trip test did not run"
    assert all(not any(child.tag in ("failure", "error", "skipped") for child in case)
               for case in integration), "Full backup Android test failed or was skipped"
    print("Backup/font coverage: 14 JVM tests and Android round-trip passed")


if __name__ == "__main__":
    check_reports(Path("app/build/test-results/testCiUnitTest"),
                  Path("app/build/outputs/androidTest-results"))
