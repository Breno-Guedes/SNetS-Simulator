import csv
import gzip
import sys
from pathlib import Path


def files_for(root):
    return sorted(root.glob("load_*/rep_*/dataset*.csv")) + sorted(
        root.glob("load_*/rep_*/dataset*.csv.gz")
    )


def open_csv(path, mode):
    if path.suffix == ".gz":
        return gzip.open(path, mode + "t", encoding="utf-8", newline="")
    return open(path, mode, encoding="utf-8", newline="")


def consolidate(input_dir, output):
    paths = files_for(Path(input_dir))
    if not paths:
        raise SystemExit("Nenhum dataset encontrado em " + str(input_dir))
    with open_csv(paths[0], "r") as source:
        reader = csv.reader(source)
        header = next(reader)
    with open_csv(Path(output), "w") as target:
        writer = csv.writer(target, lineterminator="\n")
        writer.writerow(header)
        for path in paths:
            with open_csv(path, "r") as source:
                reader = csv.reader(source)
                next(reader)
                writer.writerows(reader)


if __name__ == "__main__":
    if len(sys.argv) != 3:
        raise SystemExit("Uso: python scripts/consolidate_dataset.py INPUT_DIR OUTPUT.csv")
    consolidate(sys.argv[1], sys.argv[2])
