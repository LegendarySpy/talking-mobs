#!/bin/sh
# usage: modrinth.sh <version> <changelog-file> <jar>...   (DRY_RUN=1 prints instead of uploading)
set -eu
api=${MODRINTH_API:-https://api.modrinth.com}
project=928jEnIO
fabric_api=P7dR8mSH
version=$1
changelog=$2
shift 2
published=$(curl -sS --fail "$api/v2/project/$project/version" -H "User-Agent: talking-mobs-release" | jq -r '.[].version_number')

for jar in "$@"; do
	name=$(basename "$jar" .jar)
	loader=$(echo "$name" | cut -d- -f2)
	mc=$(echo "$name" | cut -d- -f3)
	case $loader in
		fabric) label=Fabric; deps="[{\"project_id\":\"$fabric_api\",\"dependency_type\":\"required\"}]" ;;
		neoforge) label=NeoForge; deps="[]" ;;
		*) echo "cannot tell the loader of $jar"; exit 1 ;;
	esac
	number="$version+$loader.$mc"
	if echo "$published" | grep -qxF "$number"; then
		echo "$number is already on Modrinth"
		continue
	fi
	data=$(jq -cn \
		--arg project "$project" --arg number "$number" --arg name "$version for $label $mc" \
		--arg loader "$loader" --arg mc "$mc" --rawfile changelog "$changelog" --argjson deps "$deps" \
		'{project_id: $project, version_number: $number, name: $name, changelog: $changelog,
		  version_type: "release", featured: true, status: "listed", loaders: [$loader],
		  game_versions: [$mc], dependencies: $deps, file_parts: ["jar"], primary_file: "jar"}')
	if [ "${DRY_RUN:-}" = 1 ]; then
		printf "%s\n" "$data"
		continue
	fi
	curl --fail-with-body -sS "$api/v2/version" \
		-H "Authorization: $MODRINTH_TOKEN" \
		-H "User-Agent: talking-mobs-release" \
		--form-string "data=$data" \
		-F "jar=@$jar;type=application/java-archive"
	echo
	echo "published $number to Modrinth"
done
