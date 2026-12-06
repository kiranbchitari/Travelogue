package com.travelogue.app.data.sync

import com.travelogue.app.data.db.entity.*
import kotlinx.serialization.KSerializer

enum class Scope { USER, TRIP }

/** A column holding the local id of a row in another synced table. */
data class Ref(val field: String, val parent: String, val required: Boolean = true)

/**
 * How one Room table maps onto its Supabase table. Columns are the entity's fields in snake_case;
 * [refs] are translated between local ids and server uuids, and [files] are uploaded to Storage.
 */
class SyncTable<E : Any>(
    val name: String,
    val scope: Scope,
    val serializer: KSerializer<E>,
    val key: (E) -> String,
    val refs: List<Ref> = emptyList(),
    val files: List<String> = emptyList(),
    /** Loads the rows with these local keys. */
    val load: suspend SyncDao.(List<String>) -> List<E>,
    /** Inserts or updates a row from the server and returns its local id (or -1 when it was an update). */
    val save: suspend SyncDao.(E) -> Long,
    /** SQL and arguments that delete the row with this local key. */
    val delete: (String) -> Pair<String, Array<Any>>,
    /** Whether the row has an autoincrement Long id (as opposed to a composite key). */
    val hasId: Boolean = true,
)

private fun ids(keys: List<String>) = keys.mapNotNull { it.toLongOrNull() }
private fun byId(table: String): (String) -> Pair<String, Array<Any>> = { k -> "DELETE FROM `$table` WHERE id = ?" to arrayOf(k.toLong()) }
private fun trip(field: String = "tripId") = Ref(field, "trips")

/** Every synced table, parents before children: pushes and pulls run in this order. */
val SYNC_TABLES: List<SyncTable<*>> = listOf(
    SyncTable(
        "travellers", Scope.USER, TravellerEntity.serializer(), { it.id.toString() },
        load = { travellers(ids(it)) }, save = { upsertTraveller(it) }, delete = byId("travellers"),
    ),
    SyncTable(
        "expense_categories", Scope.USER, ExpenseCategoryEntity.serializer(), { it.id.toString() },
        load = { categories(ids(it)) }, save = { upsertCategory(it) }, delete = byId("expense_categories"),
    ),
    SyncTable(
        "holidays", Scope.USER, HolidayEntity.serializer(), { "${it.owner}:${it.date.toEpochDay()}" },
        load = { keys -> val k = keys.toSet(); holidays().filter { "${it.owner}:${it.date.toEpochDay()}" in k } },
        save = { upsertHoliday(it) },
        delete = { k -> "DELETE FROM holidays WHERE owner = ? AND date = ?" to arrayOf(k.substringBeforeLast(':'), k.substringAfterLast(':').toLong()) },
        hasId = false,
    ),
    SyncTable(
        "trips", Scope.TRIP, TripEntity.serializer(), { it.id.toString() },
        files = listOf("coverPath"),
        load = { trips(ids(it)) }, save = { upsertTrip(it) }, delete = byId("trips"),
    ),
    SyncTable(
        "trip_travellers", Scope.TRIP, TripTravellerEntity.serializer(), { "${it.tripId}:${it.travellerId}" },
        refs = listOf(trip(), Ref("travellerId", "travellers")),
        load = { keys -> val k = keys.toSet(); tripTravellers().filter { "${it.tripId}:${it.travellerId}" in k } },
        save = { upsertTripTraveller(it) },
        delete = { k -> "DELETE FROM trip_travellers WHERE tripId = ? AND travellerId = ?" to arrayOf(k.substringBefore(':').toLong(), k.substringAfter(':').toLong()) },
        hasId = false,
    ),
    SyncTable(
        "currency_rates", Scope.TRIP, CurrencyRateEntity.serializer(), { "${it.tripId}:${it.currency}" },
        refs = listOf(trip()),
        load = { keys -> val k = keys.toSet(); currencyRates().filter { "${it.tripId}:${it.currency}" in k } },
        save = { upsertRate(it) },
        delete = { k -> "DELETE FROM currency_rates WHERE tripId = ? AND currency = ?" to arrayOf(k.substringBefore(':').toLong(), k.substringAfter(':')) },
        hasId = false,
    ),
    SyncTable(
        "itinerary_days", Scope.TRIP, ItineraryDayEntity.serializer(), { it.id.toString() }, refs = listOf(trip()),
        load = { days(ids(it)) }, save = { upsertDay(it) }, delete = byId("itinerary_days"),
    ),
    SyncTable(
        "itinerary_activities", Scope.TRIP, ItineraryActivityEntity.serializer(), { it.id.toString() },
        refs = listOf(trip(), Ref("dayId", "itinerary_days")), files = listOf("photoPath"),
        load = { activities(ids(it)) }, save = { upsertActivity(it) }, delete = byId("itinerary_activities"),
    ),
    SyncTable(
        "hotels", Scope.TRIP, HotelEntity.serializer(), { it.id.toString() }, refs = listOf(trip()),
        load = { hotels(ids(it)) }, save = { upsertHotel(it) }, delete = byId("hotels"),
    ),
    SyncTable(
        "places", Scope.TRIP, PlaceEntity.serializer(), { it.id.toString() }, refs = listOf(trip()),
        load = { places(ids(it)) }, save = { upsertPlace(it) }, delete = byId("places"),
    ),
    SyncTable(
        "bookings", Scope.TRIP, BookingEntity.serializer(), { it.id.toString() }, refs = listOf(trip()),
        load = { bookings(ids(it)) }, save = { upsertBooking(it) }, delete = byId("bookings"),
    ),
    SyncTable(
        "contacts", Scope.TRIP, TravelContactEntity.serializer(), { it.id.toString() }, refs = listOf(trip()),
        load = { contacts(ids(it)) }, save = { upsertContact(it) }, delete = byId("contacts"),
    ),
    SyncTable(
        "expenses", Scope.TRIP, ExpenseEntity.serializer(), { it.id.toString() },
        refs = listOf(trip(), Ref("paidByTravellerId", "travellers", required = false)), files = listOf("receiptPath"),
        load = { expenses(ids(it)) }, save = { upsertExpense(it) }, delete = byId("expenses"),
    ),
    SyncTable(
        "expense_splits", Scope.TRIP, ExpenseSplitEntity.serializer(), { it.id.toString() },
        refs = listOf(Ref("expenseId", "expenses"), Ref("travellerId", "travellers")),
        load = { splits(ids(it)) }, save = { upsertSplit(it) }, delete = byId("expense_splits"),
    ),
    SyncTable(
        "settlements", Scope.TRIP, SettlementEntity.serializer(), { it.id.toString() },
        refs = listOf(trip(), Ref("fromTravellerId", "travellers"), Ref("toTravellerId", "travellers")),
        load = { settlements(ids(it)) }, save = { upsertSettlement(it) }, delete = byId("settlements"),
    ),
    SyncTable(
        "diary_entries", Scope.TRIP, DiaryEntryEntity.serializer(), { it.id.toString() }, refs = listOf(trip()),
        load = { diaryEntries(ids(it)) }, save = { upsertDiaryEntry(it) }, delete = byId("diary_entries"),
    ),
    SyncTable(
        "diary_entry_tags", Scope.TRIP, DiaryEntryTagEntity.serializer(), { "${it.entryId}:${it.tagId}" },
        refs = listOf(Ref("entryId", "diary_entries")),
        load = { keys -> val k = keys.toSet(); entryTags().filter { "${it.entryId}:${it.tagId}" in k } },
        save = { upsertEntryTag(it) },
        delete = { k -> "DELETE FROM diary_entry_tags WHERE entryId = ? AND tagId = ?" to arrayOf(k.substringBefore(':').toLong(), k.substringAfter(':').toLong()) },
        hasId = false,
    ),
    SyncTable(
        "trip_photos", Scope.TRIP, TripPhotoEntity.serializer(), { it.id.toString() }, refs = listOf(trip()), files = listOf("relativePath"),
        load = { photos(ids(it)) }, save = { upsertPhoto(it) }, delete = byId("trip_photos"),
    ),
    SyncTable(
        "documents", Scope.TRIP, DocumentEntity.serializer(), { it.id.toString() }, refs = listOf(trip()), files = listOf("relativePath"),
        load = { documents(ids(it)) }, save = { upsertDocument(it) }, delete = byId("documents"),
    ),
)

val SYNC_TABLES_BY_NAME: Map<String, SyncTable<*>> = SYNC_TABLES.associateBy { it.name }

/** The table a photo's or document's ownerId points into, by its ownerType. */
fun polymorphicParent(table: String, ownerType: String?): String? = when (table) {
    "trip_photos" -> when (ownerType) {
        PhotoOwner.DIARY.name -> "diary_entries"
        PhotoOwner.HOTEL.name -> "hotels"
        PhotoOwner.PLACE.name -> "places"
        PhotoOwner.ACTIVITY.name -> "itinerary_activities"
        else -> null
    }
    "documents" -> if (ownerType == DocumentOwner.BOOKING.name) "bookings" else null
    else -> null
}
