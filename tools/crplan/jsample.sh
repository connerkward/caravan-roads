#!/bin/sh
# usage: jsample.sh <pid> <outdir> <count> <interval_s>  -- periodic jstack of a test server (read-only on the process)
pid=$1; out=$2; n=$3; iv=$4; mkdir -p "$out"
i=0; while [ $i -lt $n ]; do
  jstack $pid > "$out/$(printf %04d $i).txt" 2>/dev/null || break
  i=$((i+1)); sleep $iv
done
