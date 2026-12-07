// Rows as Supabase stores them (snake_case). Every synced row also has these columns.
export interface Synced {
  id: string
  created_by?: string | null
  updated_by?: string | null
  modified_at?: string
  deleted?: boolean
}

export interface Trip extends Synced {
  owner_id: string
  name: string
  destination: string
  country: string
  start_date: string
  end_date: string
  traveller_count: number
  description: string
  cover_path: string | null
  cover_focus_x: number
  cover_focus_y: number
  cover_zoom: number
  status: TripStatus
  budget: number
  currency: string
  travel_type: TravelType
  notes: string
  archived: boolean
  created_at: number
  updated_at: number
}

export interface Traveller extends Synced {
  user_id: string
  name: string
  created_at: number
}

export interface TripTraveller extends Synced {
  trip_id: string
  traveller_id: string
  sort_order: number
}

export interface CurrencyRate extends Synced {
  trip_id: string
  currency: string
  rate: number
}

export interface Category extends Synced {
  user_id?: string
  name: string
  icon_key: string
  color: number
  is_default: boolean
  sort_order: number
}

export interface Expense extends Synced {
  trip_id: string
  title: string
  amount: number
  currency: string
  category_name: string | null
  category_icon: string | null
  category_color: number | null
  date: string
  time: string | null
  location: string
  paid_by_traveller_id: string | null
  payment_method: PaymentMethod
  description: string
  receipt_path: string | null
  notes: string
  split_type: SplitType
  created_at: number
}

export interface ExpenseSplit extends Synced {
  trip_id: string
  expense_id: string
  traveller_id: string
  amount: number
}

export interface Settlement extends Synced {
  trip_id: string
  from_traveller_id: string
  to_traveller_id: string
  amount: number
  date: string
  note: string
  created_at: number
}

export interface HotelReview {
  overallRating: number
  cleanlinessRating: number
  locationRating: number
  serviceRating: number
  valueRating: number
  review: string
  pros: string
  cons: string
  wouldStayAgain: boolean | null
}

export interface Hotel extends Synced {
  trip_id: string
  name: string
  address: string
  check_in: string
  check_out: string
  room_type: string
  booking_reference: string
  booking_platform: string
  phone: string
  price_per_night: number
  total_price: number
  currency: string
  payment_status: PaymentStatus
  amenities: string
  review: Partial<HotelReview>
  created_at: number
}

export interface ItineraryDay extends Synced {
  trip_id: string
  date: string
  title: string
  notes: string
}

export interface Activity extends Synced {
  trip_id: string
  day_id: string
  name: string
  location: string
  start_time: string | null
  end_time: string | null
  description: string
  estimated_cost: number | null
  actual_cost: number | null
  status: ActivityStatus
  photo_path: string | null
  notes: string
  sort_order: number
}

export interface Place extends Synced {
  trip_id: string
  name: string
  address: string
  maps_url: string
  latitude: number | null
  longitude: number | null
  category: PlaceCategory
  visit_date: string | null
  description: string
  rating: number
  notes: string
  created_at: number
}

export interface Booking extends Synced {
  trip_id: string
  title: string
  type: BookingType
  provider: string
  reference: string
  from_place: string
  to_place: string
  departure: string | null
  arrival: string | null
  amount: number
  currency: string
  payment_status: PaymentStatus
  notes: string
  created_at: number
}

export interface Contact extends Synced {
  trip_id: string
  name: string
  type: ContactType
  phone: string
  whatsapp: string
  address: string
  associated_with: string
  description: string
  notes: string
  created_at: number
}

export interface DiaryEntry extends Synced {
  trip_id: string
  title: string
  body: string
  date_time: string
  location: string
  mood: Mood | null
  created_at: number
  updated_at: number
}

export interface DiaryTag extends Synced {
  trip_id: string
  entry_id: string
  tag_name: string
}

export interface Photo extends Synced {
  trip_id: string
  owner_type: PhotoOwner
  owner_id: string | null
  relative_path: string
  caption: string
  taken_at: string
  is_favourite: boolean
  width: number
  height: number
  size_bytes: number
  sort_order: number
  created_at: number
}

export interface TripDocument extends Synced {
  trip_id: string
  owner_type: 'BOOKING' | 'TRIP'
  owner_id: string | null
  relative_path: string
  file_name: string
  mime_type: string
  size_bytes: number
  created_at: number
}

export interface Person {
  trip_id: string
  user_id: string
  role: Role
  email: string
  full_name: string
  avatar_url: string
  phone: string
  joined_at: string
}

export interface PendingInvite {
  id: string
  trip_id: string
  trip_name: string
  destination: string
  start_date: string
  end_date: string
  invited_by_name: string
  invited_by_email: string
  created_at: string
  role: Role
}

export interface Profile {
  id: string
  email: string
  full_name: string
  avatar_url: string
  display_name: string
  phone: string
  photo_url: string
}

export type Role = 'owner' | 'editor' | 'viewer'

/** Every trip table, and how the app's tabs fetch them. */
export type TripTable =
  | 'trip_travellers' | 'currency_rates' | 'documents' | 'expenses' | 'expense_splits' | 'settlements' | 'hotels'
  | 'itinerary_days' | 'itinerary_activities' | 'places' | 'bookings' | 'contacts' | 'diary_entries'
  | 'diary_entry_tags' | 'trip_photos'

// ------------------------------------------------------------------------------------------------
// Enums, with the labels the Android app shows (data/db/entity/Enums.kt)
// ------------------------------------------------------------------------------------------------

function labels<K extends string>(o: Record<K, string>) {
  return o
}

export const TRIP_STATUS = labels({ PLANNING: 'Planning', UPCOMING: 'Upcoming', ONGOING: 'Ongoing', COMPLETED: 'Completed' })
export type TripStatus = keyof typeof TRIP_STATUS

export const TRAVEL_TYPE = labels({ PERSONAL: 'Personal', COUPLE: 'Couple', FAMILY: 'Family', FRIENDS: 'Friends', SOLO: 'Solo' })
export type TravelType = keyof typeof TRAVEL_TYPE

export const SPLIT_TYPE = labels({ NONE: 'Not split', EQUAL: 'Split equally', CUSTOM: 'Custom split' })
export type SplitType = keyof typeof SPLIT_TYPE

export const PAYMENT_METHOD = labels({
  CASH: 'Cash', CARD: 'Card', UPI: 'UPI', BANK_TRANSFER: 'Bank transfer', WALLET: 'Wallet', OTHER: 'Other',
})
export type PaymentMethod = keyof typeof PAYMENT_METHOD

export const PAYMENT_STATUS = labels({
  PAID: 'Paid', PARTIALLY_PAID: 'Partially paid', PENDING: 'Pending', PAY_AT_PROPERTY: 'Pay at property', REFUNDED: 'Refunded',
})
export type PaymentStatus = keyof typeof PAYMENT_STATUS

export const ACTIVITY_STATUS = labels({ PLANNED: 'Planned', COMPLETED: 'Completed', SKIPPED: 'Skipped' })
export type ActivityStatus = keyof typeof ACTIVITY_STATUS

export const PLACE_CATEGORY = labels({
  BEACH: 'Beach', RESTAURANT: 'Restaurant', ATTRACTION: 'Tourist attraction', HISTORICAL: 'Historical place',
  SHOPPING: 'Shopping', NATURE: 'Nature', ADVENTURE: 'Adventure', OTHER: 'Other',
})
export type PlaceCategory = keyof typeof PLACE_CATEGORY

export const BOOKING_TYPE = labels({
  FLIGHT: 'Flight', TRAIN: 'Train', BUS: 'Bus', HOTEL: 'Hotel', ACTIVITY: 'Activity', FERRY: 'Ferry', OTHER: 'Other',
})
export type BookingType = keyof typeof BOOKING_TYPE

export const CONTACT_TYPE = labels({
  HOTEL_RECEPTION: 'Hotel reception', HOTEL_OWNER: 'Hotel owner', TAXI_DRIVER: 'Taxi driver', AUTO_DRIVER: 'Auto driver',
  TOUR_GUIDE: 'Tour guide', TRAVEL_AGENT: 'Travel agent', EMERGENCY: 'Emergency contact', RESTAURANT: 'Restaurant', OTHER: 'Other',
})
export type ContactType = keyof typeof CONTACT_TYPE

export const MOOD = labels({
  JOYFUL: '😄 Joyful', CALM: '😌 Calm', ADVENTUROUS: '🤩 Adventurous', GRATEFUL: '🥰 Grateful',
  TIRED: '😴 Tired', REFLECTIVE: '🤔 Reflective', AMAZED: '😮 Amazed', MIXED: '😐 Mixed',
})
export type Mood = keyof typeof MOOD

export type PhotoOwner = 'GENERAL' | 'DIARY' | 'HOTEL' | 'PLACE' | 'ACTIVITY'
/** The Storage folder each kind of photo goes in, as on the phone (PhotoOwner.folder). */
export const PHOTO_FOLDER: Record<PhotoOwner, string> = {
  GENERAL: 'gallery', DIARY: 'diary', HOTEL: 'hotels', PLACE: 'places', ACTIVITY: 'activities',
}

/** The phone's default expense categories (ExpenseRepository.DefaultCategories). */
export const DEFAULT_CATEGORIES: Omit<Category, 'id'>[] = [
  ['Transportation', 'transport', 0xff2f5d62],
  ['Hotel / Accommodation', 'hotel', 0xff7a4e6b],
  ['Food', 'food', 0xffc5603c],
  ['Restaurants', 'restaurant', 0xffd98b84],
  ['Activities', 'activity', 0xff7d8f5e],
  ['Shopping', 'shopping', 0xffc99a2e],
  ['Tickets', 'ticket', 0xff52687d],
  ['Fuel', 'fuel', 0xff8c6a4f],
  ['Parking', 'parking', 0xff4e8a86],
  ['Medical', 'medical', 0xffb3412e],
  ['Other', 'other', 0xffa39a90],
].map(([name, icon_key, color], i) => ({
  name: name as string, icon_key: icon_key as string, color: color as number, is_default: true, sort_order: i,
}))

export const CATEGORY_EMOJI: Record<string, string> = {
  transport: '🚕', hotel: '🏨', food: '🍲', restaurant: '🍽️', activity: '🎟️', shopping: '🛍️', ticket: '🎫',
  fuel: '⛽', parking: '🅿️', medical: '💊', other: '•',
}

export const BOOKING_EMOJI: Record<BookingType, string> = {
  FLIGHT: '✈️', TRAIN: '🚆', BUS: '🚌', HOTEL: '🏨', ACTIVITY: '🎟️', FERRY: '⛴️', OTHER: '📄',
}

export const CURRENCIES = [
  'INR', 'USD', 'EUR', 'GBP', 'AED', 'THB', 'SGD', 'MYR', 'IDR', 'VND', 'JPY', 'LKR', 'NPR', 'BTN', 'MVR',
  'AUD', 'NZD', 'CAD', 'CHF', 'HKD', 'CNY', 'KRW', 'TRY', 'ZAR', 'SAR', 'QAR', 'OMR', 'KWD', 'BHD',
]
