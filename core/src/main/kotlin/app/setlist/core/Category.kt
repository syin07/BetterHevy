package app.setlist.core

/**
 * Exercise category (PRD 4.4).
 *
 * The constant names are stored in the database and in backup files. Never rename or
 * remove one; add new ones at the end.
 */
enum class Category(val label: String) {
    CHEST("Chest"),
    BACK("Back"),
    SHOULDERS("Shoulders"),
    ARMS("Arms"),
    LEGS("Legs"),
    CORE("Core"),
    CARDIO("Cardio"),
    OTHER("Other"),
}
