#!/usr/bin/env python3
"""Create isolated fixed-GB and minimum-feasible comparison campaigns."""

import argparse
import json
import shutil
from pathlib import Path


def read_json(path):
    with path.open(encoding="utf-8") as source:
        return json.load(source)


def write_json(path, value):
    path.write_text(json.dumps(value, separators=(",", ":")) + "\n", encoding="utf-8")


def prepare(source, destination, policy, guard_band=None):
    if destination.exists():
        raise SystemExit("Refusing to overwrite existing campaign: " + str(destination))
    shutil.copytree(source, destination, ignore=shutil.ignore_patterns("*.csv", "*.log"))

    simulation_path = destination / "simulation"
    simulation = read_json(simulation_path)
    others_path = destination / "others"
    others = read_json(others_path)
    simulation["guardBandPolicy"] = policy
    variables = others.setdefault("variables", {})
    variables["guardBandPolicy"] = policy
    variables["datasetExport.outputDir"] = "simulations/validation/REGE/datasets"
    variables["guardBandMinimum"] = "1"
    variables["guardBandMaximum"] = "8"
    if policy == "fixed":
        variables.pop("guardBandRouteStrategy", None)
        variables.pop("guardBandCongestionWeight", None)
        variables.pop("guardBandFragmentationWeight", None)
        simulation["fixedGuardBand"] = guard_band
        variables["fixedGuardBand"] = str(guard_band)
    else:
        simulation.pop("fixedGuardBand", None)
        variables.pop("fixedGuardBand", None)
        variables["guardBandStrategy"] = "minimum-feasible"
        variables["guardBandRouteStrategy"] = "lowest-spectrum"
        variables.pop("guardBandCongestionWeight", None)
        variables.pop("guardBandFragmentationWeight", None)
    write_json(simulation_path, simulation)
    write_json(others_path, others)


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--root", type=Path, default=Path("simulations/REGE"))
    parser.add_argument("--validation-root", type=Path, default=Path("simulations/validation/REGE"))
    args = parser.parse_args()
    for topology in ("cost239", "nsfnet"):
        source = args.root / topology
        for guard_band in (1, 2):
            destination = args.validation_root / "campaigns" / ("fixed%d_route" % guard_band) / topology
            prepare(source, destination, "fixed", guard_band)
        destination = args.validation_root / "campaigns" / "minimum_feasible" / topology
        prepare(source, destination, "rege")
        print("Prepared campaigns for " + topology)


if __name__ == "__main__":
    main()
