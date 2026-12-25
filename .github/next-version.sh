#!/bin/sh
# Prints the version after $1: 0.1 ... 0.10, 1.0 ... 1.10, 2.0 ...
major=${1%%.*}
minor=${1#*.}
if [ "$minor" -ge 10 ]; then echo "$((major + 1)).0"; else echo "$major.$((minor + 1))"; fi
