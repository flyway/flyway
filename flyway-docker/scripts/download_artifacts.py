import argparse
import sys
import urllib.request
from urllib.error import HTTPError
import time
from cli_utils import add_image_args


def get_repo_url(edition, version, artifact_suffix):
    if edition == "flyway":
        return f'https://github.com/flyway/flyway/releases/download/flyway-{version}/flyway-commandline-{version}{artifact_suffix}.tar.gz'
    if edition == "redgate":
        return f'https://download.red-gate.com/maven/release/com/redgate/flyway/flyway-commandline/{version}/flyway-commandline-{version}{artifact_suffix}.tar.gz'
    print("Edition should be 'flyway' or 'redgate'")
    exit(1)
    

def await_and_download_artifact(edition, version, artifact_suffix):
    url = get_repo_url(edition, version, artifact_suffix)
    while True:
        try:
            response = urllib.request.urlopen(url)
            artifact_file = open(f'flyway-commandline-{version}{artifact_suffix}.tar.gz', 'wb')
            artifact_file.write(response.read())
            response.close()
            artifact_file.close()
            break
        except HTTPError:
            time.sleep(2)
            print("Unable to download artifacts. Trying again in 2 seconds...")


def _parse_args(argv):
    parser = argparse.ArgumentParser(description="Download released Flyway command-line archives for building images.")
    add_image_args(parser)
    return parser.parse_args(argv)


if __name__ == "__main__":
    args = _parse_args(sys.argv[1:])
    await_and_download_artifact(args.edition, args.version, "")
    await_and_download_artifact(args.edition, args.version, "-linux-alpine-x64")
    
