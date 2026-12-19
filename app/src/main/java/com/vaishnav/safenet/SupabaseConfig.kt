package com.vaishnav.safenet

/**
 * SafeNet backend connection.
 * Only the Supabase publishable (anon) key lives in the app. Row Level Security
 * protects every table. NEVER put the service-role key or database password here.
 */
object SupabaseConfig {
    const val URL = "https://pcgwhkczwkpalcogicrw.supabase.co"
    const val PUBLISHABLE_KEY = "sb_publishable_hYbb1lSWa4yYcPPSejdJQQ_ScK7WluA"
    const val AUTH_REDIRECT = "com.vaishnav.safenet://login-callback"
}
