@file:Suppress("PackageDirectoryMismatch", "unused", "UNUSED_PARAMETER", "PropertyName", "ConstPropertyName")
package java.text

import java.util.Date
import java.util.Locale
import platform.Foundation.NSDate
import platform.Foundation.NSDateFormatter
import platform.Foundation.NSLocale
import platform.Foundation.dateWithTimeIntervalSince1970

class SimpleDateFormat(pattern: String, locale: Locale) {
    private val f = NSDateFormatter().apply { this.locale = NSLocale("en_US_POSIX"); dateFormat = pattern }
    fun format(d: Date): String = f.stringFromDate(NSDate.dateWithTimeIntervalSince1970(d.time / 1000.0))
}
