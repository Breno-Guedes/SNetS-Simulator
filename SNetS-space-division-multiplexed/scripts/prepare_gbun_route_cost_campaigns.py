#!/usr/bin/env python3
"""Prepare isolated minimum-feasible plus route-cost campaigns."""

import json
import argparse
import shutil
from pathlib import Path


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--strategy", choices=("minimum-feasible",
                        "threshold-guided-feasible"), default="minimum-feasible")
    parser.add_argument("--adaptive-routes", action="store_true",
                        help="expand route search from 3 to 5 and then 7 candidates")
    args = parser.parse_args()
    root = Path("simulations/REGE")
    validation_root = Path("simulations/validation/REGE")
    if args.adaptive_routes:
        campaign_name = "threshold_guided_feasible_adaptive_k_congestion_fragmentation"
    else:
        campaign_name = ("minimum_feasible_congestion_fragmentation"
                         if args.strategy == "minimum-feasible"
                         else "threshold_guided_feasible_congestion_fragmentation")
    for topology in ("cost239", "nsfnet"):
        source = root / topology
        destination = (validation_root / "campaigns"
                       / campaign_name / topology)
        if destination.exists():
            raise SystemExit("Refusing to overwrite existing campaign: " + str(destination))
        destination.mkdir(parents=True)
        for name in ("network", "traffic", "physicalLayer", "simulation", "others"):
            shutil.copy2(source / name, destination / name)

        others_path = destination / "others"
        with others_path.open(encoding="utf-8") as source_file:
            others = json.load(source_file)
        variables = others.setdefault("variables", {})
        variables["guardBandPolicy"] = "rege"
        variables["datasetExport.outputDir"] = "simulations/validation/REGE/datasets"
        variables["guardBandStrategy"] = args.strategy
        variables["guardBandRouteStrategy"] = "congestion-fragmentation"
        variables["guardBandCongestionWeight"] = "0.5"
        variables["guardBandFragmentationWeight"] = "0.5"
        variables["guardBandMinimum"] = "1"
        variables["guardBandMaximum"] = "8"
        if args.adaptive_routes:
            variables["guardBandAdaptiveRoutes"] = "true"
            variables["guardBandInitialRoutes"] = "3"
            variables["guardBandMaximumRoutes"] = "7"
            variables["guardBandRouteExpansionStep"] = "2"
        else:
            variables.pop("guardBandAdaptiveRoutes", None)
            variables.pop("guardBandInitialRoutes", None)
            variables.pop("guardBandMaximumRoutes", None)
            variables.pop("guardBandRouteExpansionStep", None)
        others_path.write_text(json.dumps(others, separators=(",", ":")) + "\n",
                               encoding="utf-8")
        print("Prepared route-cost campaign for " + topology)


if __name__ == "__main__":
    main()
