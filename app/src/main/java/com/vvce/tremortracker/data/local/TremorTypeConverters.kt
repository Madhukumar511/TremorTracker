package com.vvce.tremortracker.data.local

import androidx.room.TypeConverter
import com.vvce.tremortracker.data.model.TestType
import com.vvce.tremortracker.data.model.TremorClassification
import com.vvce.tremortracker.data.model.TremorSeverityBand

class TremorTypeConverters {

    @TypeConverter
    fun fromTestType(value: TestType): String = value.name

    @TypeConverter
    fun toTestType(value: String): TestType =
        runCatching { TestType.valueOf(value) }.getOrDefault(TestType.RESTING)

    @TypeConverter
    fun fromClassification(value: TremorClassification?): String? = value?.name

    @TypeConverter
    fun toClassification(value: String?): TremorClassification? =
        value?.let { runCatching { TremorClassification.valueOf(it) }.getOrNull() }

    @TypeConverter
    fun fromSeverityBand(value: TremorSeverityBand): String = value.name

    @TypeConverter
    fun toSeverityBand(value: String): TremorSeverityBand =
        runCatching { TremorSeverityBand.valueOf(value) }.getOrDefault(TremorSeverityBand.UNKNOWN)
}
