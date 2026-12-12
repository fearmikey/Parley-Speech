package com.fearmikey.parley.tts

/**
 * Common turn-by-turn prompts that "Download navigation phrases" synthesizes into the phrase
 * cache ahead of time (pure, JVM-tested). Written the way navigation apps say them; the cache key
 * ignores a trailing period, so "Turn left." hits "Turn left".
 */
object NavPhrases {
    private val DISTANCES = listOf("500 feet", "1000 feet", "a quarter mile", "half a mile", "1 mile", "2 miles")
    private val DISTANCE_ACTIONS = listOf(
        "turn left", "turn right", "keep left", "keep right", "make a U-turn", "take the exit", "turn slightly left",
        "turn slightly right",
    )
    private val ORDINALS = listOf("first", "second", "third", "fourth")
    private val ACTIONS = listOf(
        "Turn left", "Turn right", "Turn slightly left", "Turn slightly right", "Turn sharply left", "Turn sharply right",
        "Keep left", "Keep right", "Make a U-turn", "Make a U-turn when possible", "Continue straight", "Take the exit",
        "Take the exit on the left", "Take the exit on the right", "Merge", "Merge left", "Merge right",
        "Then turn left", "Then turn right", "Then keep left", "Then keep right", "Enter the roundabout",
        "At the roundabout, continue straight", "Recalculating", "Rerouting", "Head north", "Head south", "Head east",
        "Head west", "Continue on the current road", "Drive to the route", "You have arrived",
        "You have arrived at your destination", "Your destination is on the left", "Your destination is on the right",
        "GPS signal lost",
    )

    val ALL: List<String> by lazy {
        val list = mutableListOf<String>()
        list += ACTIONS
        for (d in DISTANCES) for (a in DISTANCE_ACTIONS) list += "In $d, $a"
        for (o in ORDINALS) list += "At the roundabout, take the $o exit"
        for (o in ORDINALS) list += "In 500 feet, at the roundabout, take the $o exit"
        list.distinct()
    }
}
