"""Create a standalone Quickstart ZIP from the current Ant preview build."""

import argparse
from pathlib import Path
from zipfile import ZIP_DEFLATED, ZipFile


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--repository", required=True, type=Path)
    parser.add_argument("--output", required=True, type=Path)
    args = parser.parse_args()
    starter = Path(__file__).resolve().parent / "ai"
    root = "ant-ai-quickstart"
    tree = {
        ".gitattributes", ".gitignore", "AGENTS.md", "README.md", "REQUIREMENT.md",
        "pom.xml", "setup.ps1", "setup.sh", "verify-result.py",
    }
    for folder in (".agents", ".github", ".mvn", "src"):
        tree.update(p.relative_to(starter).as_posix() for p in (starter / folder).rglob("*") if p.is_file())
    contents = {f"{root}/{path}": starter / path for path in sorted(tree)}
    if f"{root}/.github/workflows/ant-quickstart.yml" not in contents:
        parser.error("Starter workflow is missing")
    for artifact in ("ant-cli", *("ant-framework-" + name for name in (
        "api", "core", "data", "database", "wait", "web"
    ))):
        for suffix in ("jar", "pom"):
            path = f"ant/{artifact}/1.0.0/{artifact}-1.0.0.{suffix}"
            contents[f"{root}/.ant-bundle/repository/{path}"] = args.repository / path
    if missing := [str(path) for path in contents.values() if not path.is_file()]:
        parser.error("Missing inputs: " + ", ".join(missing))
    if args.output.exists():
        parser.error("Choose a new ZIP destination")
    with ZipFile(args.output, "x", compression=ZIP_DEFLATED) as bundle:
        for archive_path, source in contents.items():
            bundle.write(source, archive_path)
    print(args.output.resolve())


if __name__ == "__main__":
    main()
