#!/usr/bin/env bash
# Build the exact three publishable Maven GAVs for one exporter family. Each GAV
# contributes a main JAR, sources JAR, Javadoc JAR, and standalone flattened POM.
#
# Environment:
#   FAMILY        Required: client-java-exporter or client-java-sdk-exporter.
#   BASE_VERSION  Required base version, for example 0.0.1.
#   BUILD_TYPE    Optional: snapshot (default) or release.
#   SOURCE_SHA    Required for snapshots; the full 40-character source commit.
#   VERSION       Optional exact validation/release version override. Production
#                 snapshot workflows must not set it; they use BASE_VERSION and
#                 SOURCE_SHA to produce BASE-SNAPSHOT_fullSHA.
#   CLIENT_REF    Optional immutable client commit installed from source.
#   DIST_DIR      Optional output directory (default: dist).
#
# TODO(client metrics release): remove each family's CLIENT_REF source install
# after its official client release contains the metrics APIs, and update that
# family POM to use the released client version.
set -euo pipefail

: "${FAMILY:?FAMILY must be set}"
: "${BASE_VERSION:?BASE_VERSION must be set}"

readonly MODULES=(common otel prometheus)
readonly GROUP_ID=com.aerospike
BUILD_TYPE="${BUILD_TYPE:-snapshot}"
DIST_DIR="${DIST_DIR:-dist}"

case "${FAMILY}" in
  client-java-exporter)
    CLIENT_REPOSITORY=aerospike-client-java
    ;;
  client-java-sdk-exporter)
    CLIENT_REPOSITORY=aerospike-client-java-sdk
    ;;
  *)
    echo "Unsupported FAMILY: ${FAMILY}" >&2
    exit 1
    ;;
esac

if [[ -n "${VERSION:-}" ]]; then
  publish_version="${VERSION}"
elif [[ "${BUILD_TYPE}" == snapshot ]]; then
  : "${SOURCE_SHA:?SOURCE_SHA must be set for snapshots}"
  if [[ ! "${SOURCE_SHA}" =~ ^[0-9a-f]{40}$ ]]; then
    echo "SOURCE_SHA must be a full lowercase 40-character commit SHA" >&2
    exit 1
  fi
  base="${BASE_VERSION%-SNAPSHOT}"
  publish_version="${base}-SNAPSHOT_${SOURCE_SHA}"
elif [[ "${BUILD_TYPE}" == release ]]; then
  publish_version="${BASE_VERSION%-SNAPSHOT}"
else
  echo "BUILD_TYPE must be snapshot or release, got: ${BUILD_TYPE}" >&2
  exit 1
fi

if [[ -n "${CLIENT_REF:-}" ]]; then
  if [[ ! "${CLIENT_REF}" =~ ^[0-9a-f]{40}$ ]]; then
    echo "CLIENT_REF must be a full lowercase 40-character commit SHA" >&2
    exit 1
  fi
  temporary_root="${RUNNER_TEMP:-tmp/build-artifacts-${FAMILY}-${CLIENT_REF}}"
  client_dir="${temporary_root}/${CLIENT_REPOSITORY}"
  client_maven_repo="${temporary_root}/m2"
  mkdir -p "${client_maven_repo}"
  export MAVEN_ARGS="-Dmaven.repo.local=${client_maven_repo} ${MAVEN_ARGS:-}"
  echo "Installing ${CLIENT_REPOSITORY} at immutable commit ${CLIENT_REF}"
  if [[ -e "${client_dir}" ]]; then
    echo "Temporary client directory already exists: ${client_dir}" >&2
    exit 1
  fi
  git init --quiet "${client_dir}"
  git -C "${client_dir}" fetch --quiet --depth 1 \
    "https://github.com/aerospike/${CLIENT_REPOSITORY}.git" "${CLIENT_REF}"
  git -C "${client_dir}" checkout --quiet --detach FETCH_HEAD
  case "${FAMILY}" in
    client-java-exporter)
      client_version_property=aerospike.client.version
      ;;
    client-java-sdk-exporter)
      client_version_property=aerospike.client.sdk.version
      ;;
  esac
  client_version=$(mvn -B -q -ntp -f "${FAMILY}/pom.xml" \
    help:evaluate -Dexpression="${client_version_property}" -DforceStdout)
  if [[ "${CLIENT_REPOSITORY}" == aerospike-client-java ]]; then
    mvn -B -ntp -f "${client_dir}/pom.xml" -Drevision="${client_version}" \
      -pl client -am install -DskipTests
  else
    mvn -B -ntp -f "${client_dir}/pom.xml" versions:set \
      -DnewVersion="${client_version}" -DprocessAllModules=true \
      -DgenerateBackupPoms=false
    mvn -B -ntp -f "${client_dir}/pom.xml" -pl client -am install -DskipTests
  fi
else
  echo "Using the client coordinate declared by ${FAMILY}/pom.xml"
fi

echo "Packaging ${FAMILY} as ${publish_version}"
mvn -B -ntp -f "${FAMILY}/pom.xml" \
  -pl common,otel,prometheus -am \
  -Prelease-artifacts \
  -Drevision="${publish_version}" \
  -Dchangelist= \
  -Dsha1= \
  -DskipTests \
  clean package

mkdir -p "${DIST_DIR}"
if [[ -n "$(find "${DIST_DIR}" -mindepth 1 -maxdepth 1 -print -quit)" ]]; then
  echo "DIST_DIR must be empty: ${DIST_DIR}" >&2
  exit 1
fi

for module in "${MODULES[@]}"; do
  module_dir="${FAMILY}/${module}"
  artifact_id=$(
    mvn -B -q -ntp -f "${module_dir}/pom.xml" \
      -Drevision="${publish_version}" -Dchangelist= -Dsha1= \
      help:evaluate -Dexpression=project.artifactId -DforceStdout
  )

  built_version="${publish_version}"
  main_jar="${module_dir}/target/${artifact_id}-${built_version}.jar"
  flattened_pom="${module_dir}/.flattened-pom.xml"
  [[ -f "${main_jar}" ]] || { echo "Missing ${main_jar}" >&2; exit 1; }
  [[ -f "${flattened_pom}" ]] || { echo "Missing ${flattened_pom}" >&2; exit 1; }

  for classifier in "" sources javadoc; do
    suffix=""
    [[ -n "${classifier}" ]] && suffix="-${classifier}"
    source_jar="${module_dir}/target/${artifact_id}-${built_version}${suffix}.jar"
    output_jar="${DIST_DIR}/${artifact_id}-${publish_version}${suffix}.jar"
    [[ -f "${source_jar}" ]] || { echo "Missing ${source_jar}" >&2; exit 1; }
    cp "${source_jar}" "${output_jar}"

    # Shared deployment discovers Maven coordinates from pom.properties. Source
    # and Javadoc JARs do not always contain it, so inject a publish-version copy.
    descriptor_dir=$(mktemp -d)
    descriptor_path="${descriptor_dir}/META-INF/maven/${GROUP_ID}/${artifact_id}"
    mkdir -p "${descriptor_path}"
    cat > "${descriptor_path}/pom.properties" <<EOF
artifactId=${artifact_id}
groupId=${GROUP_ID}
version=${publish_version}
EOF
    jar uf "${output_jar}" -C "${descriptor_dir}" META-INF
    rm -rf "${descriptor_dir}"
  done

  output_pom="${DIST_DIR}/${artifact_id}-${publish_version}.pom"
  cp "${flattened_pom}" "${output_pom}"

  if grep -Eq '<parent>|<modules>|\$\{' "${output_pom}"; then
    echo "${output_pom} is not a standalone consumer POM" >&2
    exit 1
  fi
done

file_count=$(find "${DIST_DIR}" -maxdepth 1 -type f | wc -l | tr -d ' ')
if [[ "${file_count}" != 12 ]]; then
  echo "Expected exactly 12 unsigned files in ${DIST_DIR}, found ${file_count}" >&2
  find "${DIST_DIR}" -maxdepth 1 -type f -print >&2
  exit 1
fi

echo "Artifacts in ${DIST_DIR}:"
find "${DIST_DIR}" -maxdepth 1 -type f -print | sort
