// Public values, the same ones the Android app keeps in gradle.properties. They are safe to ship:
// the data is protected by Row Level Security, not by hiding the key. Never put a service_role key here.
export const SUPABASE_URL = import.meta.env.VITE_SUPABASE_URL || 'https://gcjloletpkdxijlmyrej.supabase.co'
export const SUPABASE_KEY = import.meta.env.VITE_SUPABASE_KEY || 'sb_publishable_tbtuOwk-Cw95BFdKb8uzkg_FnrhEZ93'
export const GOOGLE_CLIENT_ID =
  import.meta.env.VITE_GOOGLE_CLIENT_ID || '610150617394-ef6ekpgj6pun8a6pgcmcj7v4rvk4i8ir.apps.googleusercontent.com'

export const BUCKET = 'trip-media'
export const AVATARS = 'avatars'
