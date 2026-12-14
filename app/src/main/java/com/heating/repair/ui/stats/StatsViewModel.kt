package com.heating.repair.ui.stats

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.heating.repair.data.entity.TicketEntity
import com.heating.repair.data.repo.TicketRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

enum class StatsDimension(val label: String) {
    COMMUNITY("按小区"),
    BUILDING("按楼栋号"),
    DATE("按日期")
}

/** 「按日期」统计时依据的时间字段 */
enum class DateBasis(val label: String) {
    CREATED("创建时间"),
    VISIT("上门时间"),
    COMPLETED("完成时间")
}

enum class StatsScope(val label: String) {
    ALL("全部"),
    THIS_MONTH("本月")
}

data class StatRow(
    val label: String,
    val total: Int,
    val undone: Int,
    val done: Int
) {
    val share: Float get() = if (total <= 0) 0f else undone.toFloat() / total.toFloat()
}

data class StatsUiState(
    val rows: List<StatRow> = emptyList(),
    val dimension: StatsDimension = StatsDimension.COMMUNITY,
    val dateBasis: DateBasis = DateBasis.CREATED,
    val scope: StatsScope = StatsScope.ALL,
    val totalCount: Int = 0,
    val undoneCount: Int = 0,
    val doneCount: Int = 0
)

class StatsViewModel(private val repository: TicketRepository) : ViewModel() {

    private val dimension = MutableStateFlow(StatsDimension.COMMUNITY)
    private val dateBasis = MutableStateFlow(DateBasis.CREATED)
    private val scope = MutableStateFlow(StatsScope.ALL)

    val uiState: StateFlow<StatsUiState> = combine(
        repository.observeActive(),
        dimension,
        dateBasis,
        scope
    ) { all, dim, basis, currentScope ->
        val scoped = if (currentScope == StatsScope.THIS_MONTH) {
            val start = monthStart()
            all.filter { it.createdAt >= start }
        } else {
            all
        }

        val grouped: Map<String, List<TicketEntity>> = when (dim) {
            StatsDimension.COMMUNITY -> scoped.groupBy { it.community.ifBlank { "（未识别小区）" } }
            StatsDimension.BUILDING -> scoped.groupBy { it.building.ifBlank { "（未识别楼栋）" } }
            StatsDimension.DATE -> scoped.groupBy { dateLabel(it, basis) }
        }

        val rows = grouped.map { (label, tickets) ->
            StatRow(
                label = label,
                total = tickets.size,
                undone = tickets.count { !it.status.isDone },
                done = tickets.count { it.status.isDone }
            )
        }.sortedWith(
            if (dim == StatsDimension.DATE) {
                compareByDescending<StatRow> { it.label }
            } else {
                compareByDescending<StatRow> { it.total }.thenBy { it.label }
            }
        )

        StatsUiState(
            rows = rows,
            dimension = dim,
            dateBasis = basis,
            scope = currentScope,
            totalCount = scoped.size,
            undoneCount = scoped.count { !it.status.isDone },
            doneCount = scoped.count { it.status.isDone }
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), StatsUiState())

    fun setDimension(value: StatsDimension) {
        dimension.value = value
    }

    fun setDateBasis(value: DateBasis) {
        dateBasis.value = value
    }

    fun setScope(value: StatsScope) {
        scope.value = value
    }

    private fun dateLabel(ticket: TicketEntity, basis: DateBasis): String {
        val timestamp = when (basis) {
            DateBasis.CREATED -> ticket.createdAt
            DateBasis.VISIT -> ticket.visitAt
            DateBasis.COMPLETED -> ticket.completedAt
        } ?: return "（未填写）"
        return SimpleDateFormat("yyyy-MM-dd", Locale.CHINA).format(Date(timestamp))
    }

    private fun monthStart(): Long {
        val calendar = Calendar.getInstance()
        calendar.set(Calendar.DAY_OF_MONTH, 1)
        calendar.set(Calendar.HOUR_OF_DAY, 0)
        calendar.set(Calendar.MINUTE, 0)
        calendar.set(Calendar.SECOND, 0)
        calendar.set(Calendar.MILLISECOND, 0)
        return calendar.timeInMillis
    }
}
