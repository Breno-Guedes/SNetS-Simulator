import argparse
import csv
import json
import sys
from pathlib import Path


REQUIRED = {
    "loadPoint", "replication", "policy", "measurements", "utilizationSum",
    "gb1", "gb2", "gb3", "gb4", "gb5", "gb6", "gb7", "gb8",
}


def find_statistics(source, topology):
    source = Path(source)
    if source.is_file():
        paths = [source]
    elif source.is_dir():
        paths = sorted(source.rglob("*GuardBandStatistics.csv"))
    else:
        raise SystemExit("Results path does not exist: " + str(source))
    if topology and source.is_dir():
        paths = [path for path in paths if topology.lower() in path.name.lower()]
    if len(paths) != 1:
        raise SystemExit(
            "Expected exactly one *GuardBandStatistics.csv; found: "
            + ", ".join(str(path) for path in paths)
        )
    return paths[0]


def read_campaign(path, expected_guard_band=None):
    with Path(path).open(encoding="utf-8-sig", newline="") as source:
        reader = csv.DictReader(source)
        missing = sorted(REQUIRED - set(reader.fieldnames or []))
        if missing:
            raise SystemExit("Missing CSV columns: " + ", ".join(missing))
        rows = list(reader)
    if not rows:
        raise SystemExit("The statistics file contains no campaign rows.")

    loads = {}
    replications_by_load = {}
    for row in rows:
        policy = row["policy"].strip().lower()
        if policy not in ("fixed", "gbun", "rege", "rage"):
            raise SystemExit("Campaign policy must be fixed, REGE, or GBUN.")
        count = int(row["measurements"])
        histogram = [int(row["gb%d" % index]) for index in range(1, 9)]
        if expected_guard_band is None:
            fixed = histogram[7] == count and sum(histogram[:7]) == 0
        else:
            fixed = (
                policy == "fixed"
                and histogram[expected_guard_band - 1] == count
                and sum(histogram) - histogram[expected_guard_band - 1] == 0
            )
        if count <= 0 or not fixed:
            expected = "GB8" if expected_guard_band is None else "fixed GB%d" % expected_guard_band
            raise SystemExit("Campaign must use " + expected + " for every decision.")

        load = int(row["loadPoint"])
        bucket = loads.setdefault(load, {"utilization_sum": 0.0, "measurements": 0})
        bucket["utilization_sum"] += float(row["utilizationSum"])
        bucket["measurements"] += count
        replications_by_load.setdefault(load, set()).add(int(row["replication"]))

    means = {
        load: data["utilization_sum"] / data["measurements"]
        for load, data in loads.items()
    }
    highest_load = max(means)
    u_max = means[highest_load]
    if u_max <= 0.0:
        raise SystemExit("U_max must be positive to suggest thresholds.")
    step = u_max / 7.0
    unrounded = [multiplier * step for multiplier in range(7, 0, -1)]
    return highest_load, u_max, len(replications_by_load[highest_load]), unrounded


def reference_result(path, guard_band):
    load, u_max, replications, unrounded = read_campaign(
        path, expected_guard_band=guard_band)
    return {
        "guard_band": guard_band,
        "statistics_file": str(path),
        "U_max": u_max,
        "load_point_used": load,
        "replications_at_load_point": replications,
        "thresholds_unrounded": unrounded,
        "threshold_precision": "full_precision; rounding to two decimals can collapse thresholds",
    }


def main():
    parser = argparse.ArgumentParser(
        description="Suggest GBUN thresholds from fixed-guard route-utilization campaigns."
    )
    parser.add_argument("results", nargs="?",
                        help="Legacy GB8 campaign directory or statistics CSV")
    parser.add_argument("--topology", help="Topology label, e.g. Cost239 or NSFNet")
    parser.add_argument("--fixed1", type=Path,
                        help="GBUN statistics CSV from a fixed-1 campaign")
    parser.add_argument("--fixed2", type=Path,
                        help="GBUN statistics CSV from a fixed-2 campaign")
    parser.add_argument("--output", type=Path,
                        help="Output JSON path when both reference campaigns are given")
    args = parser.parse_args()

    if bool(args.fixed1) != bool(args.fixed2):
        raise SystemExit("Provide --fixed1 and --fixed2 together.")

    if args.fixed1 and args.fixed2:
        if not args.topology:
            raise SystemExit("Provide --topology to identify the topology.")
        references = {
            "fixed1": reference_result(args.fixed1, 1),
            "fixed2": reference_result(args.fixed2, 2),
        }
        output = args.output or args.fixed2.parent / (
            "suggested_thresholds_%s_fixed1_fixed2.json" % args.topology
        )
        output.parent.mkdir(parents=True, exist_ok=True)
        suggestion = {
            "topology": args.topology,
            "method": "route_utilization_Umax_divided_by_7_per_fixed_reference",
            "references": references,
            "note": (
                "The fixed-1 and fixed-2 threshold sets are intentionally kept "
                "separate. Compare them on identical offered loads and seeds; "
                "calibration alone does not guarantee lower blocking."
            ),
        }
        output.write_text(json.dumps(suggestion, indent=2, ensure_ascii=False) + "\n",
                          encoding="utf-8")
        print("Suggestion written: " + str(output))
        for label, result in references.items():
            print("%s U_max=%.17g at loadPoint=%d across %d replications" %
                  (label, result["U_max"], result["load_point_used"],
                   result["replications_at_load_point"]))
        return 0

    if not args.results:
        raise SystemExit("Provide a legacy results path or both fixed reference CSVs.")
    statistics = find_statistics(args.results, args.topology)
    topology = args.topology or statistics.name.split("_GuardBandStatistics.csv")[0]
    if not topology:
        raise SystemExit("Provide --topology to identify the topology.")
    load, u_max, replications, unrounded = read_campaign(
        statistics, expected_guard_band=None)
    output = statistics.parent / ("suggested_thresholds_%s.json" % topology)
    suggestion = {
        "topology": topology,
        "U_max": u_max,
        "load_point_used": load,
        "replications_at_load_point": replications,
        "method": "legacy_fixed_GB8_maximum_load_U_max_divided_by_7",
        "threshold_sets": {
            "unrounded": unrounded,
        },
        "threshold_precision": "full_precision; do not round to two decimals",
        "note": "Uses only the highest configured load; it does not optimize blocking.",
    }
    output.write_text(json.dumps(suggestion, indent=2, ensure_ascii=False) + "\n",
                      encoding="utf-8")
    print("Suggestion written: " + str(output))
    print("U_max=%.17g at loadPoint=%d across %d replications" %
          (u_max, load, replications))
    return 0


if __name__ == "__main__":
    sys.exit(main())
