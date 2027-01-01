"""Verify the observed ANGLE/SwiftShader GLES path, not the Vulkan-mode flag."""

import re
import sys
from pathlib import Path


def gle_adapter(surface_flinger: str) -> str:
    adapters = set(re.findall(r"^\s*GLES:\s*(.+)$", surface_flinger, flags=re.MULTILINE))
    if len(adapters) != 1:
        raise ValueError("Expected one identifiable GLES adapter")
    return adapters.pop().strip()


def verify_swangle(surface_flinger: str) -> str:
    adapter = gle_adapter(surface_flinger)
    if not ("angle" in adapter.lower() and "swiftshader" in adapter.lower()):
        raise ValueError(f"Expected ANGLE backed by SwiftShader, observed: {adapter}")
    return adapter


if __name__ == "__main__":
    try:
        print("Verified GLES adapter:", verify_swangle(Path(sys.argv[1]).read_text(errors="replace")))
    except (OSError, ValueError) as error:
        sys.exit(str(error))
