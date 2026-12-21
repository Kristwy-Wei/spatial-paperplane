#!/usr/bin/env python3
"""Normalize an AI Studio GLB without replacing its generated geometry or materials.

Run with a local environment containing trimesh and numpy. The explicit nose
direction comes from inspection of the generated model, not the GLB up axis.
"""

import argparse
import hashlib
import json
from pathlib import Path

import numpy as np
import trimesh


HALF_SPAN = {"CLASSIC": 0.35, "GLIDER": 0.43, "JET": 0.24}


def prepare(source, output, plane_type, nose):
    scene = trimesh.load(source, force="scene", process=False)
    bounds = np.asarray(scene.bounds)
    extents = bounds[1] - bounds[0]
    if not np.isfinite(bounds).all() or (extents <= 0).any():
        raise ValueError("Generated model has invalid bounds")
    triangle_count = sum(len(mesh.faces) for mesh in scene.geometry.values())
    if triangle_count <= 0 or triangle_count > 15000:
        raise ValueError("Generated model exceeds the agreed triangle budget")
    scale = min((2 * HALF_SPAN[plane_type] - 0.012) / extents[0],
                (0.18 if plane_type == "JET" else 0.108) / extents[1], 0.60 / extents[2])
    rotation = np.eye(4)
    if nose == "+z":
        rotation[0, 0] = rotation[2, 2] = -1
    transform = np.diag([scale, scale, scale, 1.0]) @ rotation
    transform[:3, 3] = -transform[:3, :3] @ bounds.mean(axis=0)
    result = trimesh.Scene()
    groups = ("GeneratedBody", "PaperWingLeft", "PaperWingRight",
              "TailStabilizer", "TwinFinAirframe")
    for group in groups:
        result.graph.update(frame_to=group, frame_from="world", matrix=np.eye(4))
    counts = {group: 0 for group in groups}
    for index, node in enumerate(scene.graph.nodes_geometry):
        node_transform, geometry = scene.graph[node]
        mesh = scene.geometry[geometry].copy()
        mesh.apply_transform(transform @ node_transform)
        material = getattr(mesh.visual, "material", None)
        if isinstance(material, trimesh.visual.material.PBRMaterial):
            floor = {"CLASSIC": [0.22, 0.18, 0.12], "GLIDER": [0.06, 0.18, 0.10], "JET": [0.03, 0.07, 0.17]}[plane_type]
            original = material.emissiveFactor
            material.emissiveFactor = np.maximum(original if original is not None else [0, 0, 0], floor)
        label = str(node).lower()
        if "wing" in label or "leading-edge" in label:
            group = "PaperWingLeft" if mesh.vertices[:, 0].mean() < 0 else "PaperWingRight"
        elif "tailplane" in label or "stabilizer" in label:
            group = "TailStabilizer"
        elif "fin" in label:
            group = "TwinFinAirframe"
        else:
            group = "GeneratedBody"
        counts[group] += len(mesh.faces)
        result.add_geometry(mesh, node_name=f"{group}_Part{index}",
                            geom_name=f"GeneratedPart{index}", parent_node_name=group)
    if not counts["PaperWingLeft"] or not counts["PaperWingRight"]:
        raise ValueError("Generated model does not expose both identifiable wings")
    output.parent.mkdir(parents=True, exist_ok=True)
    output.write_bytes(result.export(file_type="glb"))
    # Verify the exported file, rather than accepting the in-memory scene alone.
    exported = trimesh.load(output, force="scene", process=False)
    report = {"type": plane_type, "sourceSha256": hashlib.sha256(source.read_bytes()).hexdigest(),
              "assetSha256": hashlib.sha256(output.read_bytes()).hexdigest(),
              "sourceBoundsMeters": bounds.tolist(), "inspectedSourceNose": nose,
              "uniformScaleIntoPlaneLocalSpace": float(scale),
              "normalizedBounds": exported.bounds.tolist(), "triangleCount": triangle_count,
              "groups": counts, "origin": "https://3d.bytedance.net/generate/agent",
              "operation": "Generated geometry and authored PBR colors/textures; normalize, group hinges and preserve emissive accents with an MR visibility floor"}
    output.with_suffix(".json").write_text(json.dumps(report, indent=2) + "\n")
    return report


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("source", type=Path)
    parser.add_argument("output", type=Path)
    parser.add_argument("--type", choices=HALF_SPAN, required=True)
    parser.add_argument("--nose", choices=("-z", "+z"), required=True)
    args = parser.parse_args()
    print(json.dumps(prepare(args.source, args.output, args.type, args.nose), indent=2))
