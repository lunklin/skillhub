"""Small deterministic workload. The observer verifies both exit code and result."""
import sys

if sys.argv[1:] == ["sample-ok"]:
    print("synthetic-document")
elif sys.argv[1:] == ["sample-invalid"]:
    sys.exit(3)
else:
    sys.exit(4)
