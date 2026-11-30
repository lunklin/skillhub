"""Pinned entry step: select the classifier for the two synthetic test inputs."""
import sys

if sys.argv[1:] not in (["sample-ok"], ["sample-invalid"]):
    sys.exit(4)
print("invoke-classifier")
