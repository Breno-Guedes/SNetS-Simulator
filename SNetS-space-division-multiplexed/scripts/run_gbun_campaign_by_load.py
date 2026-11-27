#!/usr/bin/env python3
"""Run a multi-load GBUN campaign one load point per JVM, then merge its CSVs.

For load point i, this runner applies the simulator's exact affine arrival rule
(`arrivalRate + i * arrivalRateIncrease`) to the traffic file and sets the
single-point simulation's increment to zero. Replication seeds remain
`seedBase + replication`, matching SimulationManagement.
"""

import argparse
import csv
import json
import re
import shutil
import subprocess
from datetime import datetime, timezone
from pathlib import Path


def read_json(path):
    return json.loads(path.read_text(encoding="utf-8"))


def write_json(path, value):
    path.write_text(json.dumps(value, ensure_ascii=False, indent=2) + "\n",
                    encoding="utf-8")


def prepare_load_scenario(source, destination, load_point):
    shutil.copytree(source, destination)
    simulation_path = destination / "simulation"
    simulation = read_json(simulation_path)
    simulation["loadPoints"] = 1
    write_json(simulation_path, simulation)

    traffic_path = destination / "traffic"
    traffic = read_json(traffic_path)
    for request_generator in traffic["requestGenerators"]:
        request_generator["arrivalRate"] += (
            load_point * request_generator.get("arrivalRateIncrease", 0.0))
        request_generator["arrivalRateIncrease"] = 0.0
    write_json(traffic_path, traffic)

    others_path = destination / "others"
    others = read_json(others_path)
    others.setdefault("variables", {})["datasetExport.enabled"] = "false"
    write_json(others_path, others)
    return simulation, others


def merge_csvs(load_directories, load_indices, output_directory, topology):
    names = sorted(path.name for path in load_directories[0].glob("*.csv"))
    for source_name in names:
        name = re.sub(r"^load_\d+_", topology.lower() + "_", source_name)
        output_path = output_directory / name
        with output_path.open("w", newline="", encoding="utf-8") as target:
            writer = csv.writer(target)
            header_written = False
            for directory, load_index in zip(load_directories, load_indices):
                run_name = re.sub(r"^load_\d+_", "load_" + str(load_index) + "_",
                                  source_name)
                source_path = directory / run_name
                if not source_path.is_file():
                    raise FileNotFoundError("Missing campaign output: " + str(source_path))
                with source_path.open(newline="", encoding="utf-8-sig") as source:
                    reader = csv.reader(source)
                    try:
                        header = next(reader)
                    except StopIteration:
                        continue
                    load_column = next((index for index, field in enumerate(header)
                                        if field.strip().lower() == "loadpoint"), None)
                    if load_column is None:
                        raise ValueError("No loadPoint column in " + str(source_path))
                    if not header_written:
                        writer.writerow(header)
                        header_written = True
                    for row in reader:
                        if not row:
                            writer.writerow(row)
                            continue
                        row[load_column] = str(load_index)
                        writer.writerow(row)


def reported_runtime(log_path):
    text = log_path.read_text(encoding="utf-8", errors="replace")
    match = re.findall(r"Total simulation time \(s\):\s*([0-9.eE+-]+)", text)
    return float(match[-1]) if match else None


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--scenario", required=True, type=Path,
                        help="directory containing network, traffic, physicalLayer, others, simulation")
    parser.add_argument("--output", required=True, type=Path,
                        help="new directory for per-load runs and merged CSV files")
    parser.add_argument("--jar", type=Path,
                        default=Path("target/snets-1.0-SNAPSHOT-jar-with-dependencies.jar"))
    parser.add_argument("--topology", required=True)
    parser.add_argument("--java", default="java")
    parser.add_argument("--merge-only", action="store_true",
                        help="merge and validate existing load_N outputs without rerunning")
    args = parser.parse_args()

    repository = Path.cwd().resolve()
    source = args.scenario.resolve()
    output = args.output.resolve()
    jar = args.jar.resolve()
    if not source.is_dir():
        raise FileNotFoundError("Scenario directory not found: " + str(source))
    if not jar.is_file():
        raise FileNotFoundError("Simulator JAR not found: " + str(jar))
    if output.exists() and not args.merge_only:
        raise FileExistsError("Output already exists; choose a new path: " + str(output))
    if args.merge_only and not output.is_dir():
        raise FileNotFoundError("Existing output directory not found: " + str(output))

    original_simulation = read_json(source / "simulation")
    original_others = read_json(source / "others")
    load_points = int(original_simulation["loadPoints"])
    if not args.merge_only:
        output.mkdir(parents=True)
    load_directories = []
    runtimes = []
    started_at = datetime.now(timezone.utc).isoformat()

    for load_point in range(load_points):
        destination = output / ("load_" + str(load_point))
        log_path = output / ("load_" + str(load_point) + ".log")
        if args.merge_only:
            if not destination.is_dir() or not log_path.is_file():
                raise FileNotFoundError("Missing completed per-load run: " + str(destination))
        else:
            simulation, _ = prepare_load_scenario(source, destination, load_point)
            print("Running", args.topology, "load point", load_point + 1, "of", load_points,
                  "with", simulation["requests"], "requests x", simulation["replications"],
                  "replications", flush=True)
            with log_path.open("w", encoding="utf-8") as log:
                subprocess.run([args.java, "-jar", str(jar), str(destination)],
                               cwd=repository, stdout=log, stderr=subprocess.STDOUT, check=True)
        log_text = log_path.read_text(encoding="utf-8", errors="replace")
        if "finish!" not in log_text:
            raise RuntimeError("Simulation did not reach the normal finish marker; see "
                               + str(log_path))
        if re.search(r"ArrayIndexOutOfBoundsException|OutOfMemoryError|Exception in thread",
                     log_text):
            raise RuntimeError("Simulation log contains an execution error; see "
                               + str(log_path))
        runtime = reported_runtime(log_path)
        runtimes.append({"loadPoint": load_point, "simulatorReportedSeconds": runtime})
        if not args.merge_only:
            print("Completed load point", load_point, "runtime_s=", runtime,
                  "log=", log_path, flush=True)
        load_directories.append(destination)

    merge_csvs(load_directories, list(range(load_points)), output, args.topology)
    guard_stats = output / (args.topology.lower() + "_GuardBandStatistics.csv")
    with guard_stats.open(newline="", encoding="utf-8-sig") as source_stats:
        guard_rows = list(csv.DictReader(source_stats))
    expected_rows = load_points * int(original_simulation["replications"])
    if len(guard_rows) != expected_rows:
        raise RuntimeError("Expected " + str(expected_rows) + " GuardBandStatistics rows, got "
                           + str(len(guard_rows)))
    if any(int(row.get("measurements", 0)) <= 0 for row in guard_rows):
        raise RuntimeError("Campaign contains a replication with no GBUN measurements")
    manifest = {
        "topology": args.topology,
        "startedAtUtc": started_at,
        "finishedAtUtc": datetime.now(timezone.utc).isoformat(),
        "requestsPerReplication": original_simulation["requests"],
        "replicationsPerLoadPoint": original_simulation["replications"],
        "loadPoints": load_points,
        "seedBase": original_others.get("variables", {}).get("seedBase"),
        "method": "separate JVM per load point; traffic rate = base + loadPoint * arrivalRateIncrease",
        "datasetExportEnabled": False,
        "runtimeByLoadPoint": runtimes,
    }
    write_json(output / "campaign_manifest.json", manifest)
    print("Merged campaign CSVs in", output, flush=True)


if __name__ == "__main__":
    main()
