package com.example.autotapper

/** כל ההגדרות לכיוונון במקום אחד */
object Config {
    /** כמה מקטינים את צילום המסך לפני הניתוח (4 = רבע מהרוחב והגובה). גבוה = מהיר יותר */
    const val DOWNSCALE = 4

    /** לבן: כל ערוצי הצבע (R,G,B) מעל הערך הזה */
    const val WHITE_MIN = 225

    /** זהב: טווחי צבע (ברירת מחדל מתאימה ל-#FFC107 ול-#FFD700) */
    const val GOLD_R_MIN = 200
    const val GOLD_G_MIN = 150
    const val GOLD_G_MAX = 235
    const val GOLD_B_MAX = 110

    /** התעלמות מפס עליון במסך (חלק יחסי מהגובה) כדי לא לזהות טקסט/ניקוד לבן. 0.0 = לא להתעלם */
    const val IGNORE_TOP_FRAC = 0.10f

    /** גודל מינימלי/מקסימלי של ריבוע, כחלק מרוחב המסך */
    const val MIN_SIZE_FRAC = 0.012f
    const val MAX_SIZE_FRAC = 0.25f

    /** כמה מהמלבן החוסם חייב להיות מלא בצבע (מסנן אותיות ורעשים) */
    const val MIN_FILL = 0.70f

    /** היסט לחיצה כלפי מטה (חלק מגובה המסך) - מפצה על כך שהריבוע ממשיך ליפול עד שהלחיצה מגיעה */
    const val LEAD_Y_FRAC = 0.02f

    /** מרווח בין לחיצות בתוך אותו גל (מילישניות) */
    const val TAP_GAP_MS = 8L
}
