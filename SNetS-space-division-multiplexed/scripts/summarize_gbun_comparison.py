#!/usr/bin/env python3
"""Summarize paired GBUN campaign CSVs and export guard-band distributions."""

import argparse
import csv
import math
from pathlib import Path
import statistics


T_95 = {1: 12.706, 2: 4.303, 3: 3.182, 4: 2.776, 5: 2.571,
        6: 2.447, 7: 2.365, 8: 2.306, 9: 2.262, 10: 2.228,
        11: 2.201, 12: 2.179, 13: 2.160, 14: 2.145, 15: 2.131,
        16: 2.120, 17: 2.110, 18: 2.101, 19: 2.093, 20: 2.086}


def read_rows(path):
    with path.open(newline="", encoding="utf-8-sig") as source:
        return list(csv.DictReader(source))


def replication_values(row):
    values = []
    for key, value in row.items():
        if key and key.strip().lower().startswith("rep") and value not in (None, ""):
            values.append(float(value))
    return values


def mean_ci(values):
    if not values:
        return None, None, None
    mean = statistics.mean(values)
    if len(values) < 2:
        return mean, None, None
    margin = T_95.get(len(values) - 1, 1.96) * statistics.stdev(values) / math.sqrt(len(values))
    return mean, mean - margin, mean + margin


def file_for(directory, topology, suffix):
    path = directory / (topology.lower() + "_" + suffix + ".csv")
    if not path.is_file():
        raise FileNotFoundError("Expected campaign output: " + str(path))
    return path


def add_metric_rows(output, topology, baseline, updated, name, rows_a, rows_b,
                    exact_metric=None, starts_with=None, category_key=None):
    def indexed(rows):
        result = {}
        for row in rows:
            metric = row.get("Metrics", "")
            if exact_metric is not None and metric != exact_metric:
                continue
            if starts_with is not None and not metric.startswith(starts_with):
                continue
            category = row.get(category_key, "") if category_key else (
                metric if starts_with is not None else "")
            key = (int(row["LoadPoint"]), category)
            result[key] = replication_values(row)
        return result

    a_by_key = indexed(rows_a)
    b_by_key = indexed(rows_b)
    for key in sorted(set(a_by_key) & set(b_by_key)):
        load, category = key
        a = a_by_key[key]
        b = b_by_key[key]
        count = min(len(a), len(b))
        a = a[:count]
        b = b[:count]
        differences = [new - old for old, new in zip(a, b)]
        old_mean, old_low, old_high = mean_ci(a)
        new_mean, new_low, new_high = mean_ci(b)
        diff_mean, diff_low, diff_high = mean_ci(differences)
        output.append({
            "topology": topology,
            "loadPoint": load,
            "metric": name,
            "category": category,
            "replications": count,
            "baseline_mean": old_mean,
            "baseline_ci95_low": old_low,
            "baseline_ci95_high": old_high,
            "updated_mean": new_mean,
            "updated_ci95_low": new_low,
            "updated_ci95_high": new_high,
            "paired_difference_updated_minus_baseline": diff_mean,
            "paired_difference_ci95_low": diff_low,
            "paired_difference_ci95_high": diff_high,
        })


def read_guard_stats(path):
    rows = read_rows(path)
    if not rows or "loadPoint" not in rows[0]:
        raise ValueError("Invalid GuardBandStatistics CSV: " + str(path))
    return rows


def append_guard_metrics(output, topology, baseline, updated):
    stats_a = read_guard_stats(baseline)
    stats_b = read_guard_stats(updated)
    for field, label, per_decision in (
            ("generatedRequests", "generated_requests_after_transient", False),
            ("blockedRequests", "blocked_requests_after_transient", False),
            ("acceptedRequests", "accepted_requests_after_transient", False),
            ("utilizationSum", "gbun_reserved_network_utilization_mean_per_decision", True),
            ("dataUtilizationSum", "gbun_data_utilization_mean_per_decision", True),
            ("guardBandUtilizationSum", "gbun_guard_utilization_mean_per_decision", True),
            ("dataSlotsSum", "mean_data_slots_per_decision", True),
            ("guardBandSlotsSum", "mean_guard_slots_per_decision", True)):
        if field not in stats_a[0] or field not in stats_b[0]:
            continue
        def indexed(rows):
            result = {}
            for row in rows:
                key = int(row["loadPoint"])
                denominator = float(row["measurements"]) if per_decision else 1.0
                result.setdefault(key, {})[int(row["replication"])] = float(row[field]) / denominator
            return result
        a_by_load = indexed(stats_a)
        b_by_load = indexed(stats_b)
        for load in sorted(set(a_by_load) & set(b_by_load)):
            replication_ids = sorted(set(a_by_load[load]) & set(b_by_load[load]))
            a = [a_by_load[load][rep] for rep in replication_ids]
            b = [b_by_load[load][rep] for rep in replication_ids]
            differences = [new - old for old, new in zip(a, b)]
            old_mean, old_low, old_high = mean_ci(a)
            new_mean, new_low, new_high = mean_ci(b)
            diff_mean, diff_low, diff_high = mean_ci(differences)
            output.append({
                "topology": topology, "loadPoint": load, "metric": label,
                "category": "", "replications": len(replication_ids),
                "baseline_mean": old_mean, "baseline_ci95_low": old_low,
                "baseline_ci95_high": old_high, "updated_mean": new_mean,
                "updated_ci95_low": new_low, "updated_ci95_high": new_high,
                "paired_difference_updated_minus_baseline": diff_mean,
                "paired_difference_ci95_low": diff_low,
                "paired_difference_ci95_high": diff_high,
            })


def write_guard_distribution(output_path, topology, label, stats):
    totals = {}
    for row in stats:
        load = int(row["loadPoint"])
        for guard in range(1, 9):
            field = "gb" + str(guard)
            count = int(row.get(field, 0) or 0)
            totals[(load, guard)] = totals.get((load, guard), 0) + count
    rows = []
    for load in sorted({key[0] for key in totals}):
        denominator = sum(totals[(load, guard)] for guard in range(1, 9))
        for guard in range(1, 9):
            count = totals[(load, guard)]
            rows.append({"topology": topology, "policy": label, "loadPoint": load,
                         "guardBand": guard, "selections": count,
                         "percent": (100.0 * count / denominator) if denominator else 0.0})
    with output_path.open("w", newline="", encoding="utf-8") as target:
        writer = csv.DictWriter(target, fieldnames=["topology", "policy", "loadPoint",
                                                    "guardBand", "selections", "percent"])
        writer.writeheader()
        writer.writerows(rows)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--topology", required=True, help="Cost239 or NSFNet")
    parser.add_argument("--baseline", required=True, type=Path, help="GBUN with published thresholds")
    parser.add_argument("--updated", required=True, type=Path, help="calibrated GBUN campaign")
    parser.add_argument("--output-dir", type=Path, help="defaults to the updated campaign directory")
    args = parser.parse_args()
    output_dir = args.output_dir or args.updated
    output_dir.mkdir(parents=True, exist_ok=True)
    topology = args.topology
    metrics = []

    blocking_a = read_rows(file_for(args.baseline, topology, "BlockingProbability"))
    blocking_b = read_rows(file_for(args.updated, topology, "BlockingProbability"))
    add_metric_rows(metrics, topology, args.baseline, args.updated, "blocking_probability",
                    blocking_a, blocking_b, exact_metric="Blocking probability")
    for metric, suffix, exact in (
            ("bandwidth_blocking_probability", "BandwidthBlockingProbability",
             "Bandwidth blocking probability"),
            ("spectrum_utilization_data_only", "SpectrumUtilization", "Utilization")):
        add_metric_rows(metrics, topology, args.baseline, args.updated, metric,
                        read_rows(file_for(args.baseline, topology, suffix)),
                        read_rows(file_for(args.updated, topology, suffix)), exact_metric=exact)
    add_metric_rows(metrics, topology, args.baseline, args.updated,
                    "blocking_probability_by_cause", blocking_a, blocking_b,
                    starts_with="Blocking probability by")
    frag_a = read_rows(file_for(args.baseline, topology, "RelativeFragmentation"))
    frag_b = read_rows(file_for(args.updated, topology, "RelativeFragmentation"))
    add_metric_rows(metrics, topology, args.baseline, args.updated,
                    "relative_fragmentation_by_spectrum_size", frag_a, frag_b,
                    starts_with="Relative fragmentation", category_key="spectrum size (c)")
    append_guard_metrics(metrics, topology,
                         file_for(args.baseline, topology, "GuardBandStatistics"),
                         file_for(args.updated, topology, "GuardBandStatistics"))

    fields = ["topology", "loadPoint", "metric", "category", "replications",
              "baseline_mean", "baseline_ci95_low", "baseline_ci95_high",
              "updated_mean", "updated_ci95_low", "updated_ci95_high",
              "paired_difference_updated_minus_baseline",
              "paired_difference_ci95_low", "paired_difference_ci95_high"]
    comparison_path = output_dir / (topology.lower() + "_comparison.csv")
    with comparison_path.open("w", newline="", encoding="utf-8") as target:
        writer = csv.DictWriter(target, fieldnames=fields)
        writer.writeheader()
        writer.writerows(metrics)

    for directory, policy in ((args.baseline, "published_thresholds"),
                              (args.updated, "calibrated_thresholds")):
        distribution_path = output_dir / (topology.lower() + "_guard_band_distribution_"
                                          + policy + ".csv")
        write_guard_distribution(distribution_path, topology, policy,
                                 read_guard_stats(file_for(directory, topology, "GuardBandStatistics")))
    print("Wrote", comparison_path)
    print("Wrote guard-band distributions for both policies")


if __name__ == "__main__":
    main()
