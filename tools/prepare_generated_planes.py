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


HALF_SPAN = {"CLASSIC": 0.35, "GLIDER": 0.43, "JET": 0.24, "FLYING_WING": 0.40, "CRUISER": 0.32}


def grip_surface(scene):
    """Intersect the actual fixed fuselage underside, away from animated wings."""
    nodes = [node for node in scene.graph.nodes_geometry if str(node).startswith("GeneratedBody")]
    triangles = np.concatenate([
        trimesh.transform_points(scene.geometry[scene.graph[node][1]].vertices,
                                 scene.graph[node][0])[scene.geometry[scene.graph[node][1]].faces]
        for node in nodes])
    target = np.array([0.0, 0.04])  # Center spine, slightly aft of the airframe center.
    projected = triangles[:, :, [0, 2]]
    a = projected[:, 0]
    v, w, d = projected[:, 1] - a, projected[:, 2] - a, target - a
    denominator = v[:, 0] * w[:, 1] - w[:, 0] * v[:, 1]
    valid = np.abs(denominator) > 1e-10
    u, q = np.zeros(len(triangles)), np.zeros(len(triangles))
    u[valid] = (d[valid, 0] * w[valid, 1] - w[valid, 0] * d[valid, 1]) / denominator[valid]
    q[valid] = (v[valid, 0] * d[valid, 1] - d[valid, 0] * v[valid, 1]) / denominator[valid]
    inside = valid & (u >= -1e-6) & (q >= -1e-6) & (u + q <= 1 + 1e-6)
    weights = np.stack([1 - u - q, u, q], axis=1)
    points = (triangles * weights[:, :, None]).sum(axis=1)
    candidates = np.flatnonzero(inside)
    if not len(candidates):
        raise ValueError("No real fuselage surface at the central grip")
    index = candidates[np.argmin(points[candidates, 1])]
    return {"normalizedGripPoint": points[index].tolist(),
            "gripSurfaceProof": {"group": "GeneratedBody", "triangle": triangles[index].tolist(),
                                 "barycentric": weights[index].tolist(),
                                 "method": "lowest actual fuselage triangle at x=0, z=0.04"}}


def prepare(source, output, plane_type, nose):
    scene = trimesh.load(source, force="scene", process=False)
    bounds = np.asarray(scene.bounds)
    extents = bounds[1] - bounds[0]
    if not np.isfinite(bounds).all() or (extents <= 0).any():
        raise ValueError("Generated model has invalid bounds")
    triangle_count = sum(len(mesh.faces) for mesh in scene.geometry.values())
    if triangle_count <= 0 or triangle_count > 15000:
        raise ValueError("Generated model exceeds the agreed triangle budget")
    rotation = np.eye(4)
    if nose == "+z":
        rotation[0, 0] = rotation[2, 2] = -1
    elif nose == "+y":
        # AI Studio's front image slot produced a vertical XY airframe from the top view.
        # Its inspected +Y nose becomes flight -Z; source thickness +Z becomes world +Y.
        rotation[:3, :3] = [[1, 0, 0], [0, 0, 1], [0, -1, 0]]
    rotated_extents = np.abs(rotation[:3, :3]) @ extents
    scale = min((2 * HALF_SPAN[plane_type] - 0.012) / rotated_extents[0],
                (0.18 if plane_type in ("JET", "CRUISER") else 0.108) / rotated_extents[1],
                0.60 / rotated_extents[2])
    transform = np.diag([scale, scale, scale, 1.0]) @ rotation
    transform[:3, 3] = -transform[:3, :3] @ bounds.mean(axis=0)
    # Retain each generated wing's actual center-spine pivot, including its children.
    parents = {child: parent for parent, child, _ in scene.graph.to_edgelist()}
    def main_wing(node):
        name = str(node).lower()
        return name in ("left_wing", "right_wing", "left_main_wing", "right_main_wing") or name.endswith("main wing - spine pivot") or name.endswith("wing | center-spine pivot")
    roots = [node for node in scene.graph.nodes if main_wing(node)]
    if len(roots) != 2:
        raise ValueError("Expected exactly two source-authored wing pivots")
    pivots = {}
    source_pivots = {}
    wing_groups = {}
    for node in roots:
        left = "left" in str(node).lower()
        if nose == "+z":
            left = not left
        group = "PaperWingLeft" if left else "PaperWingRight"
        matrix, _ = scene.graph[node]
        source_pivots[group] = (transform @ matrix)[:3, 3]
        pivots[group] = source_pivots[group].copy()
        pivots[group][0] = 0.0
        wing_groups[node] = group
    def ancestry(node):
        path = []
        while node is not None and node not in path:
            path.append(node)
            node = parents.get(node)
        return path
    orientation_proof = None
    if nose == "+y":
        vertices = np.concatenate([trimesh.transform_points(scene.geometry[scene.graph[node][1]].vertices,
                                                            scene.graph[node][0])
                                   for node in scene.graph.nodes_geometry])
        y = vertices[:, 1]; span = np.ptp(y)
        front = vertices[y >= y.max() - span * 0.10]
        rear = vertices[y <= y.min() + span * 0.10]
        if np.ptp(rear[:, 0]) <= np.ptp(front[:, 0]) * 1.5:
            raise ValueError("Image-generated flying-wing nose is not opposite the broad trailing edge")
        tip = vertices[np.argmax(y)]; tail = rear.mean(axis=0)
        normalized_tip, normalized_tail = trimesh.transform_points(np.array([tip, tail]), transform)
        if normalized_tip[2] >= 0 or normalized_tail[2] <= 0:
            raise ValueError("Image-generated flying wing reverses the inspected nose")
        orientation_proof = {"method": "actual narrow positive-Y nose opposite broad zigzag trailing edge",
                             "sourceNose": "+y", "normalizedNosePoint": normalized_tip.tolist(),
                             "normalizedTailPoint": normalized_tail.tolist()}
    elif plane_type in ("JET", "FLYING_WING", "CRUISER"):
        body = np.concatenate([trimesh.transform_points(scene.geometry[scene.graph[node][1]].vertices,
                                                        scene.graph[node][0])
                               for node in scene.graph.nodes_geometry if "fuselage" in ancestry(node)])
        front = body[body[:, 2] <= body[:, 2].min() + np.ptp(body[:, 2]) * 0.10]
        rear = body[body[:, 2] >= body[:, 2].max() - np.ptp(body[:, 2]) * 0.10]
        if "tail_assembly" in scene.graph.nodes:
            tail = scene.graph["tail_assembly"][0][:3, 3]
            if tail[2] <= bounds.mean(axis=0)[2]:
                raise ValueError("Authored tail does not confirm the inspected negative-Z nose")
            method = "authored tail assembly behind fuselage tip"
        else:
            if np.ptp(rear[:, 0]) <= np.ptp(front[:, 0]) * 1.5:
                raise ValueError("Fuselage taper does not confirm the inspected negative-Z nose")
            tail = rear.mean(axis=0)
            method = "narrow fuselage nose opposite broad rear airframe"
        tip = body[np.argmin(body[:, 2])]
        normalized_tip, normalized_tail = trimesh.transform_points(np.array([tip, tail]), transform)
        if normalized_tip[2] >= 0 or normalized_tail[2] <= 0:
            raise ValueError("Normalized model reverses the anatomically verified nose and tail")
        orientation_proof = {"method": method, "sourceNose": "-z",
                             "normalizedNosePoint": normalized_tip.tolist(),
                             "normalizedTailPoint": normalized_tail.tolist()}
    result = trimesh.Scene()
    groups = ("GeneratedBody", "PaperWingLeft", "PaperWingRight", "TailStabilizer", "TwinFinAirframe")
    for group in groups:
        matrix = np.eye(4)
        if group in pivots:
            matrix[:3, 3] = pivots[group]
        result.graph.update(frame_to=group, frame_from="world", matrix=matrix)
    counts = {group: 0 for group in groups}
    fin_triangles = 0
    for index, node in enumerate(scene.graph.nodes_geometry):
        node_transform, geometry = scene.graph[node]
        mesh = scene.geometry[geometry].copy()
        mesh.apply_transform(transform @ node_transform)
        material = getattr(mesh.visual, "material", None)
        if isinstance(material, trimesh.visual.material.PBRMaterial):
            floor = {"CLASSIC": [0.22, 0.18, 0.12], "GLIDER": [0.06, 0.18, 0.10], "JET": [0.03, 0.07, 0.17],
                     "FLYING_WING": [0.05, 0.04, 0.11], "CRUISER": [0.12, 0.10, 0.08]}[plane_type]
            original = material.emissiveFactor
            material.emissiveFactor = np.maximum(original if original is not None else [0, 0, 0], floor)
        label = str(node).lower()
        path = ancestry(node)
        wing = next((wing_groups[ancestor] for ancestor in path if ancestor in wing_groups), None)
        fin = any("vertical fin" in str(ancestor).lower() for ancestor in path)
        if wing:
            group = wing
            mesh.apply_translation(-pivots[group])
        elif "tailplane" in label or "stabilizer" in label:
            group = "TailStabilizer"
        else:
            group = "GeneratedBody"
        counts[group] += len(mesh.faces)
        if fin:
            fin_triangles += len(mesh.faces)
        name = f"GeneratedFin_Part{index}" if fin else f"{group}_Part{index}"
        result.add_geometry(mesh, node_name=name,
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
              "groups": counts, "finTriangles": fin_triangles,
              "authoredWingPivots": {key: value.tolist() for key, value in source_pivots.items()},
              "normalizedWingPivots": {key: value.tolist() for key, value in pivots.items()}, "origin": "https://3d.bytedance.net/generate/agent",
              "operation": "Generated geometry and authored PBR colors/textures; normalize, group hinges and preserve emissive accents with an MR visibility floor"}
    if orientation_proof is not None:
        report["orientationProof"] = orientation_proof
    report.update(grip_surface(exported))
    output.with_suffix(".json").write_text(json.dumps(report, indent=2) + "\n")
    return report


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("source", type=Path)
    parser.add_argument("output", type=Path)
    parser.add_argument("--type", choices=HALF_SPAN, required=True)
    parser.add_argument("--nose", choices=("-z", "+z", "+y"), required=True)
    args = parser.parse_args()
    print(json.dumps(prepare(args.source, args.output, args.type, args.nose), indent=2))
