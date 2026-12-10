import argparse

EDITIONS = ["flyway", "redgate"]

def add_image_args(parser: argparse.ArgumentParser, test_mode_help: str = "") -> None:
  parser.add_argument("--edition", required=True, choices=EDITIONS, help="Image edition: flyway (OSS) or redgate")
  parser.add_argument("--version", required=True, help="Flyway version used to tag the images (e.g. 10.20.0)")
  if test_mode_help:
    parser.add_argument("--test-mode", action="store_true", help=test_mode_help)
