#!/bin/bash

set -eu

: "${runtime_dep_url_env:?Set runtime_dep_url_env from the artifactory-share ConfigMap}"
: "${loader_path_env:?Set loader_path_env to the directory for additional notifier JARs}"

provider_jar="${loader_path_env%/}/kernel-smsserviceprovider-msg91.jar"
download=$(mktemp "${provider_jar}.XXXXXX")
trap 'rm -f "$download"' EXIT

echo "Downloading MSG91 SMS provider from Artifactory"
wget "${runtime_dep_url_env%/}/kernel-smsserviceprovider-msg91.jar" -O "$download"
mv -f "$download" "$provider_jar"
trap - EXIT

exec "$@"
