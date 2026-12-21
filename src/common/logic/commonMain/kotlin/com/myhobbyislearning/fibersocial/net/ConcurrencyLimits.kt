package com.myhobbyislearning.fibersocial.net

/**
 * How many Ravelry requests one fan-out may have in flight at once. A group page fans out
 * one request per topic and a background sync one per group or saved event, so without a
 * cap a busy account fires dozens of simultaneous requests: likely to hit Ravelry's rate
 * limit, and a burst of concurrent 401s competes with the token refresh.
 */
internal const val FAN_OUT_CONCURRENCY = 4
