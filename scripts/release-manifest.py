"""记录本次选中服务的固定镜像 digest；部署端合并未选服务的现有版本。"""
import argparse
import datetime
import json
import subprocess
from pathlib import Path

SERVICES = ('identity', 'resource', 'support')


def build_manifest(registry, tag, services):
    if not services or len(services) != len(set(services)) or not set(services) <= set(SERVICES):
        raise ValueError('Select one or more distinct D services: identity, resource, support')
    revision = subprocess.check_output(['git', 'rev-parse', 'HEAD'], text=True).strip()
    images = {}
    for service in services:
        repository = f'{registry}/platform-{service}-service'
        image = f'{repository}:{tag}'
        digests = json.loads(subprocess.check_output(
            ['docker', 'image', 'inspect', image, '--format', '{{json .RepoDigests}}'], text=True))
        matches = [item for item in digests or [] if item.startswith(repository + '@sha256:')]
        if len(matches) != 1:
            raise ValueError(f'Expected one pushed digest for {image}')
        images[service] = matches[0]
    return {'schemaVersion': 2, 'backendCommit': revision,
            'createdAt': datetime.datetime.now(datetime.timezone.utc).isoformat(),
            'images': images, 'serviceCommits': {service: revision for service in images}}


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--registry', required=True)
    parser.add_argument('--tag', required=True)
    parser.add_argument('--services', nargs='+', choices=SERVICES, default=list(SERVICES))
    parser.add_argument('--output', type=Path, required=True)
    args = parser.parse_args()
    release = build_manifest(args.registry, args.tag, args.services)
    args.output.write_text(json.dumps(release, indent=2) + '\n', encoding='utf-8')
    print(f'Recorded {len(release["images"])} service image digests in {args.output}')


if __name__ == '__main__':
    main()
