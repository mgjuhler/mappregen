package io.github.mgjuhler.mappregen.core;

/** A chunk position, free of Minecraft types so the planner stays plain JVM code. */
public record ChunkXZ(int x, int z) {
}
