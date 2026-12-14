package com.xatune.app.model

data class BlockPlacement(val block: CourseBlock, val lane: Int, val count: Int)
/** Split overlapping connected groups into lanes so that every course remains tappable. */
fun placeBlocks(blocks: List<CourseBlock>): List<BlockPlacement> = blocks.groupBy { it.day }.values.flatMap { day ->
    val groups = mutableListOf<MutableList<CourseBlock>>()
    day.sortedWith(compareBy({ it.start }, { it.end })).forEach { block ->
        val last = groups.lastOrNull()
        if (last != null && block.start <= last.maxOf { it.end }) last.add(block) else groups.add(mutableListOf(block))
    }
    groups.flatMap { group ->
        val ends = mutableListOf<Int>()
        val assigned = group.map { block ->
            val free = ends.indexOfFirst { it < block.start }
            val lane = if (free < 0) { ends.add(block.end); ends.lastIndex } else { ends[free] = block.end; free }
            block to lane
        }
        assigned.map { (block, lane) -> BlockPlacement(block, lane, ends.size) }
    }
}

data class BlockGroup(
    val day: Int,
    val start: Int,
    val end: Int,
    val blocks: List<CourseBlock>
) {
    val isConflict: Boolean get() = blocks.size > 1
}

/** Group overlapping blocks on the same day into connected clusters. */
fun groupOverlappingBlocks(blocks: List<CourseBlock>): List<BlockGroup> =
    blocks.groupBy { it.day }.toSortedMap().values.flatMap { dayBlocks ->
        val groups = mutableListOf<MutableList<CourseBlock>>()
        dayBlocks
            .sortedWith(compareBy({ it.start }, { it.end }, { it.name }, { it.room }, { it.key }))
            .forEach { block ->
                val last = groups.lastOrNull()
                if (last != null && block.start <= last.maxOf { it.end }) {
                    last.add(block)
                } else {
                    groups.add(mutableListOf(block))
                }
            }
        groups.map { cluster ->
            BlockGroup(
                day = cluster.first().day,
                start = cluster.minOf { it.start },
                end = cluster.maxOf { it.end },
                blocks = cluster
            )
        }
    }
