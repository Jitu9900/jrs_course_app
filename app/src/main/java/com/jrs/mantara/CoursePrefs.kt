package com.jrs.mantara

import android.content.Context

object CoursePrefs {
    private const val PREFS = "jrs_mantara_prefs"
    private const val KEY_MY_COURSES = "my_courses_set"

    fun getMyCourseNames(context: Context): MutableSet<String> {
        val sp = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        return (sp.getStringSet(KEY_MY_COURSES, emptySet()) ?: emptySet()).toMutableSet()
    }

    fun isEnrolled(context: Context, fileName: String): Boolean {
        return getMyCourseNames(context).contains(fileName)
    }

    fun toggleEnroll(context: Context, fileName: String): Boolean {
        val sp = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val set = getMyCourseNames(context)
        val nowEnrolled = if (set.contains(fileName)) {
            set.remove(fileName)
            false
        } else {
            set.add(fileName)
            true
        }
        sp.edit().putStringSet(KEY_MY_COURSES, set).apply()
        return nowEnrolled
    }

    fun ensureDefaultEnrollment(context: Context, courses: List<CourseRepoFile>) {
        val sp = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (!sp.contains(KEY_MY_COURSES) && courses.isNotEmpty()) {
            sp.edit().putStringSet(KEY_MY_COURSES, courses.map { it.fileName }.toSet()).apply()
        }
    }
}
