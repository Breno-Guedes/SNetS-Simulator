#!/usr/bin/env python3
"""Prepare paired GBUN route-cost runs that differ only by physical-impact weight."""

import json
import shutil
from pathlib import Path


ROOT = Path("simulations/REGE")
CAMPAIGN = Path("simulations/validation/REGE/campaigns/physical_impact_route_cost_comparison")
INPUTS = ("network", "traffic", "physicalLayer", "simulation", "others")
WEIGHT_KEY = "guardBandPhysicalImpactWeight"


def load_json(path):
    return json.loads(path.read_text(encoding="utf-8"))


def write_json(path, data):
    path.write_text(json.dumps(data, ensure_ascii=False, separators=(",", ":")) + "\n",
                    encoding="utf-8")


def main():
    if CAMPAIGN.exists():
        raise SystemExit("Refusing to overwrite existing comparison: " + str(CAMPAIGN))

    for arm, physical_weight in (("baseline", "0.0"), ("physical_impact", "0.25")):
        for topology in ("cost239", "nsfnet"):
            source = ROOT / topology
            destination = CAMPAIGN / arm / topology
            destination.mkdir(parents=True)
            for name in INPUTS:
                shutil.copy2(source / name, destination / name)

            simulation = load_json(destination / "simulation")
            others = load_json(destination / "others")
            variables = others.setdefault("variables", {})
            if simulation.get("loadPoints") != 10 or simulation.get("replications") != 5:
                raise ValueError("Unexpected official campaign dimensions in " + str(source))
            if variables.get("guardBandStrategy") != "threshold-guided-feasible":
                raise ValueError("Expected threshold-guided-feasible in " + str(source))
            if variables.get("guardBandRouteStrategy") != "congestion-fragmentation":
                raise ValueError("Expected congestion-fragmentation in " + str(source))
            variables[WEIGHT_KEY] = physical_weight
            variables["datasetExport.enabled"] = "false"
            variables["datasetExport.outputDir"] = "simulations/validation/REGE/datasets"
            write_json(destination / "others", others)

    for topology in ("cost239", "nsfnet"):
        baseline = load_json(CAMPAIGN / "baseline" / topology / "others")["variables"]
        updated = load_json(CAMPAIGN / "physical_impact" / topology / "others")["variables"]
        baseline.pop(WEIGHT_KEY)
        updated.pop(WEIGHT_KEY)
        if baseline != updated:
            raise ValueError("Comparison inputs differ beyond physical-impact weight: " + topology)

    print("Prepared paired comparison in", CAMPAIGN)
    print("Only guardBandPhysicalImpactWeight differs: baseline=0.0, physical_impact=0.25")


if __name__ == "__main__":
    main()
