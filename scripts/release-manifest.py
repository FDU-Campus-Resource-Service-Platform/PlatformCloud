"""Record the immutable image digests built from one backend Git commit."""
import argparse
import datetime
import json
import subprocess
from pathlib import Path

parser = argparse.ArgumentParser(description=__doc__)
parser.add_argument('--registry', required=True)
parser.add_argument('--tag', required=True)
parser.add_argument('--output', type=Path, required=True)
args = parser.parse_args()
revision = subprocess.check_output(['git', 'rev-parse', 'HEAD'], text=True).strip()
images = {}
for service in ('identity', 'resource', 'support', 'maintenance'):
    image = f'{args.registry}/platform-{service}-service:{args.tag}'
    digests = json.loads(subprocess.check_output(['docker', 'image', 'inspect', image, '--format', '{{json .RepoDigests}}'], text=True))
    matches = [item for item in digests if item.startswith(image.rsplit(':', 1)[0] + '@sha256:')]
    if len(matches) != 1:
        raise SystemExit(f'Expected one pushed digest for {image}')
    images[service] = matches[0]
args.output.write_text(json.dumps({'schemaVersion': 1, 'backendCommit': revision,
    'createdAt': datetime.datetime.now(datetime.timezone.utc).isoformat(), 'images': images}, indent=2) + '\n', encoding='utf-8')
print(f'Recorded {len(images)} service image digests in {args.output}')
