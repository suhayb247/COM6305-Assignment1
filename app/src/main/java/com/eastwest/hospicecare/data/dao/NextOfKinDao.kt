package com.eastwest.hospicecare.data.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.eastwest.hospicecare.data.entity.NextOfKin

/** Next-of-kin access, always scoped to one patient. */
@Dao
interface NextOfKinDao {

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(nextOfKin: NextOfKin)

    // US-05: receptionists update next-of-kin contact details.
    @Update
    suspend fun update(nextOfKin: NextOfKin)

    @Query("SELECT * FROM next_of_kin WHERE patientId = :patientId ORDER BY name")
    suspend fun findForPatient(patientId: String): List<NextOfKin>
}
