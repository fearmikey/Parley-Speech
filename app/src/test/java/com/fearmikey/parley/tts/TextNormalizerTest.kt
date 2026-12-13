package com.fearmikey.parley.tts

import com.fearmikey.parley.data.Pronunciation
import org.junit.Assert.assertEquals
import org.junit.Test

class TextNormalizerTest {
    private val n = TextNormalizer()
    private fun norm(s: String) = n.normalize(s)

    @Test fun streetTypesAfterAName() {
        assertEquals("Turn left onto Main Street", norm("Turn left onto Main St"))
        assertEquals("Turn right onto Oak Drive", norm("Turn right onto Oak Dr"))
        assertEquals("Elm Avenue, Sunset Boulevard, Mill Road, Pine Lane, Birch Court",
            norm("Elm Ave, Sunset Blvd, Mill Rd, Pine Ln, Birch Ct"))
        assertEquals("Lake Circle, Union Place, Town Square, Vista Terrace", norm("Lake Cir, Union Pl, Town Sq, Vista Ter"))
        assertEquals("Dallas Parkway, LBJ Freeway, Central Expressway", norm("Dallas Pkwy, LBJ Fwy, Central Expy"))
        assertEquals("5th Street", norm("5th St"))
    }

    @Test fun upperCaseAbbreviationsToo() {
        assertEquals("MAIN Street", norm("MAIN ST"))
        assertEquals("OAK Avenue", norm("OAK AVE"))
    }

    @Test fun lowercaseWordsAreLeftAlone() {
        assertEquals("the st and dr in lowercase stay", norm("the st and dr in lowercase stay"))
        assertEquals("Stay on the road", norm("Stay on the road"))
    }

    @Test fun saintAndDoctorBeforeAName() {
        assertEquals("Welcome to Saint Louis", norm("Welcome to St. Louis"))
        assertEquals("Saint Louis is ahead", norm("St. Louis is ahead"))
        assertEquals("Turn onto Saint Johns Road", norm("Turn onto St Johns Rd"))
        assertEquals("Call Doctor Lee", norm("Call Dr. Lee"))
        assertEquals("Visit Saint Paul", norm("Visit St Paul"))
        assertEquals("Mount Vernon and Fort Worth", norm("Mt. Vernon and Ft. Worth"))
    }

    @Test fun streetBeforeACapitalizedWordWhenItFollowsAName() {
        assertEquals("Main Street. Then turn left", norm("Main St. Then turn left"))
        assertEquals("Martin Luther King Jr Drive", norm("Martin Luther King Jr Dr"))
    }

    @Test fun abbreviationPeriodKeptOnlyAtSentenceEnd() {
        assertEquals("Turn left onto Elm Street.", norm("Turn left onto Elm St."))
        assertEquals("Elm Street and Oak Avenue", norm("Elm St. and Oak Ave"))
        assertEquals("Take Elm Street and go", norm("Take Elm St. and go"))
    }

    @Test fun highwaysBeforeNumbers() {
        assertEquals("Merge onto Highway 75", norm("Merge onto Hwy 75"))
    }

    @Test fun interstatesAndUsRoutes() {
        assertEquals("Take Interstate 35 North", norm("Take I-35 N"))
        assertEquals("Take Interstate 35E toward Dallas", norm("Take I-35E toward Dallas"))
        assertEquals("Merge onto U S 75 South", norm("Merge onto US-75 S"))
        assertEquals("Continue on U S 380", norm("Continue on US 380"))
        assertEquals("Exit onto State Highway 121 and F M 1709", norm("Exit onto SH-121 and FM 1709"))
        assertEquals("Interstate 30 West", norm("IH-30 W"))
    }

    @Test fun usAsAWordIsNotARoute() {
        assertEquals("Join US for dinner", norm("Join US for dinner"))
        assertEquals("I think I-like it", norm("I think I-like it"))
    }

    @Test fun compassAfterRoadOrBeforeName() {
        assertEquals("Main Street North", norm("Main St N"))
        assertEquals("North Main Street", norm("N Main St"))
        assertEquals("Southwest 5th Avenue", norm("SW 5th Ave"))
        assertEquals("Turn onto East Mockingbird Lane", norm("Turn onto E Mockingbird Ln"))
    }

    @Test fun compassLettersElsewhereStay() {
        assertEquals("George W. Bush", norm("George W. Bush"))
        assertEquals("Plan B and option E", norm("Plan B and option E"))
        assertEquals("Exit 5 N", norm("Exit 5 N"))
    }

    @Test fun unitsAfterNumbers() {
        assertEquals("In 500 feet, turn left", norm("In 500 ft, turn left"))
        assertEquals("In 1 mile, keep right", norm("In 1 mi, keep right"))
        assertEquals("In 0.5 miles", norm("In 0.5 mi"))
        assertEquals("In 1,000 feet", norm("In 1,000 ft"))
        assertEquals("200 kilometers, 65 miles per hour, 80 kilometers per hour", norm("200km, 65 mph, 80 km/h"))
        assertEquals("Arriving in 5 minutes.", norm("Arriving in 5 min."))
        assertEquals("1 hour 20 minutes", norm("1 hr 20 mins"))
    }

    @Test fun unitsWithoutNumbersStay() {
        assertEquals("mi casa, ft lauderdale", norm("mi casa, ft lauderdale"))
        assertEquals("Model X5 ft", norm("Model X5 ft"))
    }

    @Test fun builtInsCanBeTurnedOff() {
        val off = TextNormalizer(builtIns = false)
        assertEquals("Take I-35 N to St. Louis, 500 ft", off.normalize("Take I-35 N to St. Louis, 500 ft"))
    }

    @Test fun userWordsWholeWordAndCaseAware() {
        val u = TextNormalizer(true, listOf(Pronunciation("Gif", "Jif"), Pronunciation("nginx", "engine x")))
        assertEquals("Jif files, but GIF stays and Gifts stay", u.normalize("Gif files, but GIF stays and Gifts stay"))
        assertEquals("engine x and engine x", u.normalize("nginx and NGINX"))
    }

    @Test fun userWordsWinOverBuiltIns() {
        val u = TextNormalizer(true, listOf(Pronunciation("St", "Saint")))
        assertEquals("Main Saint", u.normalize("Main St"))
    }

    @Test fun userWordsWithPunctuationAndSpecialChars() {
        val u = TextNormalizer(false, listOf(Pronunciation("C++", "C plus plus"), Pronunciation("Coit Rd", "Coyt Road"),
            Pronunciation("Coit", "Coyt"), Pronunciation("$5", "five bucks")))
        assertEquals("I like C plus plus.", u.normalize("I like C++."))
        assertEquals("Turn onto Coyt Road near Coyt", u.normalize("Turn onto Coit Rd near Coit"))
        assertEquals("It costs five bucks", u.normalize("It costs $5"))
    }

    @Test fun blankUserEntriesIgnored() {
        val u = TextNormalizer(false, listOf(Pronunciation("  ", "x"), Pronunciation("", "y")))
        assertEquals("unchanged", u.normalize("unchanged"))
    }

    @Test fun typicalNavigationPrompt() {
        assertEquals("In a quarter mile, turn right onto North Central Expressway, then merge onto Interstate 635 East.",
            norm("In a quarter mile, turn right onto N Central Expy, then merge onto I-635 E."))
    }
}
