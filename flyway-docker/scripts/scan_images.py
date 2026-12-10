"""Scan locally built Flyway Docker images for vulnerabilities with Snyk.

Called from the Docker tests workflow (.github/workflows/zz-docker-tests.yml) after
build_images.py has created the images. Needs the Snyk CLI on the PATH and a SNYK_TOKEN.

For each image tag of the requested edition/version, runs `snyk container test`, which
checks both the OS packages in the image and the Java libraries bundled in it. The build
fails only on high or critical issues that have an upgrade available (--fail-on=upgradable).

Snyk's console output is very long, so it is not printed to the log. Instead, each image
gets two files in --output-dir:
  <image>.json  Snyk's results, summarised for the log by .github/scripts/snyk_summary.py
  <image>.txt   Snyk's raw console output, kept for debugging
If Snyk itself fails rather than reporting findings, the end of the raw output is printed.

Every image is scanned even if an earlier one fails, so one run reports all findings.

Exit codes follow Snyk's convention:
  0 - no image failed the scan
  1 - at least one image has issues that need fixing
  2 - Snyk could not complete the scan of at least one image
"""
import sys
import os
import re
import glob
import subprocess
from typing import List
import argparse
from docker_utils import ensure_image, get_all_tags
from cli_utils import add_image_args

SNYK_RESULT_EXIT_CODES = (0, 1)
OUTPUT_TAIL_LINES = 50

def _parse_args(argv: List[str]) -> argparse.Namespace:
  p = argparse.ArgumentParser(description="Run Snyk scan against built Flyway / Redgate images.")
  add_image_args(p, "Only scan the base variant (plus mongo).")
  p.add_argument("--snyk-policy", required=True, help="Path to the .snyk policy file")
  p.add_argument("--dry-run", "-n", action="store_true", help="Print planned docker run commands without executing")
  p.add_argument("--output-dir", default="snyk_results", help="Folder for each image's Snyk JSON results and console output")
  return p.parse_args(argv)

def _result_name(image: str) -> str:
  """File-safe name for an image tag, e.g. redgate/flyway:11.0.0-mongo -> redgate_flyway_11.0.0-mongo."""
  return re.sub(r"[^A-Za-z0-9._-]", "_", image)

def _scan_command(image: str, snyk_policy: str, json_file: str) -> str:
  return f"snyk container test {image} --severity-threshold=high --fail-on=upgradable --policy-path={snyk_policy} --json-file-output={json_file}"

def _print_output_tail(output_file: str):
  with open(output_file, encoding="utf-8", errors="replace") as output:
    for line in output.read().splitlines()[-OUTPUT_TAIL_LINES:]:
      print(line)

def overall_exit_code(exit_codes: List[int]) -> int:
  """Combine per-image Snyk exit codes; a scan that could not complete outranks found issues."""
  failures = [code for code in exit_codes if code != 0]
  if not failures:
    return 0
  if any(code not in SNYK_RESULT_EXIT_CODES for code in failures):
    return 2
  return 1

def main(argv: List[str]) -> int:
  args = _parse_args(argv)

  tags = get_all_tags(args.test_mode, args.edition, args.version)
  images: List[str] = [tag.as_docker_tag() for tag in tags]

  planned = []
  for image in images:
    result = os.path.join(args.output_dir, _result_name(image))
    planned.append((image, _scan_command(image, args.snyk_policy, f"{result}.json"), f"{result}.txt"))

  if args.dry_run:
    print("Dry run: the following test commands would execute (order preserved):")
    for i, (_, command, _) in enumerate(planned, 1):
      print(f"{i:02d}. {command}")
    return 0

  for image in images:
    ensure_image(image)

  os.makedirs(args.output_dir, exist_ok=True)
  for stale in glob.glob(os.path.join(args.output_dir, "*.json")) + glob.glob(os.path.join(args.output_dir, "*.txt")):
    os.remove(stale)

  exit_codes: List[int] = []
  for image, command, output_file in planned:
    print(command, flush=True)
    with open(output_file, "w", encoding="utf-8") as output:
      exit_code = subprocess.run(command, shell=True, stdout=output, stderr=subprocess.STDOUT).returncode
    exit_codes.append(exit_code)
    if exit_code not in SNYK_RESULT_EXIT_CODES:
      print(f"::error::Snyk failed to scan {image} (exit code {exit_code}). Last lines of its output:", flush=True)
      _print_output_tail(output_file)

  return overall_exit_code(exit_codes)


if __name__ == "__main__":
  sys.exit(main(sys.argv[1:]))
