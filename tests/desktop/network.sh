#!/usr/bin/env bash
# Runs a command with a network that has an address and a default route but no other computer: unshare -rn network.sh <command>...
set -euo pipefail
ip link set lo up
ip link add test0 type dummy
ip address add 10.0.0.2/24 dev test0
ip link set test0 up
ip route add default via 10.0.0.1
exec "$@"
