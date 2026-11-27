import argparse
import csv
import json
import sys
from collections import Counter
from pathlib import Path


REQUIRED = [
    "max_link_slots_used", "max_link_util", "max_link_active_circuits",
    "route_hops", "route_free_slots", "network_util", "modulation",
    "modulation_bits", "snr_db", "guard_band",
]
THRESHOLDS = {
    "cost239": [0.35, 0.30, 0.25, 0.20, 0.15, 0.10, 0.05],
    "nsfnet": [0.49, 0.42, 0.35, 0.28, 0.21, 0.14, 0.07],
}


def expected_guard_band(row, thresholds):
    if thresholds is None or not row.get("gbun_decision_util"):
        return int(row["guard_band"])
    utilization = float(row["gbun_decision_util"])
    for index, threshold in enumerate(thresholds):
        if utilization >= threshold:
            return index + 1
    return 8


def guard_band_matches(row, thresholds, hysteresis_fraction):
    actual = int(row["guard_band"])
    target = expected_guard_band(row, thresholds)
    if actual == target:
        return True
    if thresholds is None or hysteresis_fraction <= 0.0 or abs(actual - target) != 1:
        return False

    boundary_index = min(actual, target) - 1
    if boundary_index < 0 or boundary_index >= len(thresholds):
        return False
    boundary = thresholds[boundary_index]
    interval = float("inf")
    if boundary_index > 0:
        interval = min(interval, thresholds[boundary_index - 1] - boundary)
    if boundary_index + 1 < len(thresholds):
        interval = min(interval, boundary - thresholds[boundary_index + 1])
    dead_band = interval * hysteresis_fraction
    utilization = float(row["gbun_decision_util"])
    return abs(utilization - boundary) <= dead_band + 1e-12


def selector_configuration(path, metadata, topology):
    raw_thresholds = metadata.get("guardBandThresholds")
    raw_hysteresis = metadata.get("guardBandHysteresis")
    if raw_thresholds is None or raw_hysteresis is None:
        others_path = path.parent.parent / "others"
        if others_path.is_file():
            try:
                with others_path.open(encoding="utf-8") as source:
                    variables = json.load(source).get("variables", {})
                raw_thresholds = raw_thresholds or variables.get("guardBandThresholds")
                raw_hysteresis = raw_hysteresis or variables.get("guardBandHysteresis")
            except (OSError, ValueError, TypeError):
                pass
    if raw_thresholds:
        thresholds = [float(value.strip()) for value in raw_thresholds.split(",")]
    else:
        thresholds = THRESHOLDS.get(topology.lower())
    hysteresis_fraction = float(raw_hysteresis) if raw_hysteresis is not None else 0.0
    return thresholds, hysteresis_fraction


def read_metadata(path):
    metadata_path = path.with_name("metadata.txt")
    values = {}
    if not metadata_path.is_file():
        return values
    for line in metadata_path.read_text(encoding="utf-8").splitlines():
        if "=" in line:
            key, value = line.split("=", 1)
            values[key.strip()] = value.strip()
    return values


def positive_int(value, name):
    try:
        parsed = int(value)
    except (TypeError, ValueError):
        raise SystemExit("Metadado/parâmetro ausente ou inválido: " + name)
    if parsed <= 0:
        raise SystemExit("Metadado/parâmetro deve ser positivo: " + name)
    return parsed


def optional_positive_int(value):
    try:
        parsed = int(value)
    except (TypeError, ValueError):
        return None
    return parsed if parsed > 0 else None


def validate(path, cores=None, slots_per_core=None):
    path = Path(path)
    metadata = read_metadata(path)
    cores = positive_int(cores or metadata.get("coresPerLink"), "coresPerLink (--cores)")
    slots_per_core = optional_positive_int(slots_per_core or metadata.get("slotsPerCore"))

    with path.open(encoding="utf-8", newline="") as source:
        reader = csv.DictReader(source)
        missing = [column for column in REQUIRED if column not in reader.fieldnames]
        if missing:
            raise SystemExit("Colunas ausentes: " + ", ".join(missing))
        has_row_capacity = "max_link_total_slots" in reader.fieldnames
        rows = list(reader)

    topology = rows[0].get("topology", "") if rows else ""
    thresholds, hysteresis_fraction = selector_configuration(path, metadata, topology)

    default_link_capacity = cores * slots_per_core if slots_per_core else None
    max_slots_per_link = optional_positive_int(metadata.get("maxSlotsPerLink"))
    if max_slots_per_link is None:
        if default_link_capacity is not None:
            max_slots_per_link = default_link_capacity
        elif has_row_capacity and rows:
            max_slots_per_link = max(
                positive_int(row["max_link_total_slots"], "max_link_total_slots")
                for row in rows
            )
        else:
            raise SystemExit(
                "Informe slots por nucleo ou inclua maxSlotsPerLink e "
                "max_link_total_slots para capacidades variaveis."
            )
    if not has_row_capacity and default_link_capacity is None:
        raise SystemExit(
            "Informe --slots-per-core quando o CSV nao tiver max_link_total_slots."
        )

    classes = Counter(int(row["guard_band"]) for row in rows)
    def row_capacity(row):
        if has_row_capacity and row.get("max_link_total_slots"):
            return positive_int(row["max_link_total_slots"], "max_link_total_slots")
        return default_link_capacity

    checks = {
        "T1_schema": all(
            1 <= int(row["guard_band"]) <= 8
            and 0 <= float(row["max_link_util"]) <= 1
            and 0 <= float(row["network_util"]) <= 1
            and int(row["route_hops"]) >= 1
            and int(row["max_link_slots_used"]) <= row_capacity(row)
            and int(row["route_free_slots"])
            <= max_slots_per_link * int(row["route_hops"])
            for row in rows
        ),
        "T2_max_link_relation": all(
            abs(
                float(row["max_link_util"])
                - int(row["max_link_slots_used"]) / row_capacity(row)
            ) < 1e-9
            for row in rows
        ),
        "T3_guard_band_label": all(
            guard_band_matches(row, thresholds, hysteresis_fraction) for row in rows
        ),
        "T7_class_coverege": all(classes[index] > 0 for index in range(1, 9)),
    }
    report = path.with_name("dataset_report.md")
    with report.open("w", encoding="utf-8") as target:
        target.write("# Dataset report\n\n")
        target.write("Rows: %d\n\n" % len(rows))
        target.write("Cores per link: %d\n\n" % cores)
        target.write("Slots per core: %s\n\n" %
                     (str(slots_per_core) if slots_per_core is not None else "variable; row capacity used"))
        target.write("Maximum link capacity: %d slots\n\n" % max_slots_per_link)
        if thresholds is not None:
            target.write("Guard-band thresholds: %s\n\n" %
                         ",".join(format(value, ".12g") for value in thresholds))
            target.write("Guard-band hysteresis fraction: %s\n\n" %
                         format(hysteresis_fraction, ".12g"))
        target.write("## Class histogram\n\n")
        for index in range(1, 9):
            target.write("- BG %d: %d\n" % (index, classes[index]))
        target.write("\n## Acceptance checks\n\n")
        missing_classes = [str(index) for index in range(1, 9) if classes[index] == 0]
        for name, result in checks.items():
            status = "PASS" if result else "FAIL"
            if name == "T7_class_coverege" and not result:
                status = "PARTIAL (not observed: BG " + ", BG ".join(missing_classes) + ")"
            target.write("- %s: %s\n" % (name, status))
        target.write("\nT3 accepts the direct threshold class or an adjacent class inside the configured hysteresis dead band.\n")
        if missing_classes:
            target.write("Unobserved classes: BG " + ", BG ".join(missing_classes) +
                         ". This is coverege information, not a data-integrity failure.\n")
        if rows and "gbun_decision_util" in rows[0]:
            equal = sum(
                abs(float(row["network_util"]) - float(row["gbun_decision_util"])) < 1e-12
                for row in rows
            )
            difference = sum(
                abs(float(row["network_util"]) - float(row["gbun_decision_util"]))
                for row in rows
            ) / len(rows)
            target.write("\nNetwork/decision utilization equality: %.2f%%\n" %
                         (100.0 * equal / len(rows)))
            target.write("Mean absolute utilization difference: %.12g\n" % difference)
        target.write("\nT4 and T8 require paired simulation executions and are not "
                     "inferable from one CSV.\n")
    return checks


def main():
    parser = argparse.ArgumentParser(description="Valida o dataset GBUN usando metadados de capacidade.")
    parser.add_argument("dataset", type=Path)
    parser.add_argument("--cores", type=int, help="Núcleos por enlace, caso não esteja em metadata.txt")
    parser.add_argument("--slots-per-core", type=int,
                        help="Slots por núcleo, caso não esteja em metadata.txt")
    args = parser.parse_args()
    checks = validate(args.dataset, args.cores, args.slots_per_core)
    for name, result in checks.items():
        status = "PASS" if result else "FAIL"
        if name == "T7_class_coverege" and not result:
            status = "PARTIAL (see dataset_report.md for unobserved classes)"
        print("%s: %s" % (name, status))
    if not all(result for name, result in checks.items()
               if name != "T7_class_coverege"):
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main())
