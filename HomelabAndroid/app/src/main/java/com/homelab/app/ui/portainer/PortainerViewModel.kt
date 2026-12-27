package com.homelab.app.ui.portainer

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.homelab.app.data.local.SettingsManager
import com.homelab.app.data.remote.dto.portainer.PortainerContainer
import com.homelab.app.data.remote.dto.portainer.PortainerEndpoint
import com.homelab.app.data.repository.PortainerRepository
import com.homelab.app.data.repository.ServicesRepository
import com.homelab.app.domain.model.ServiceConnection
import com.homelab.app.util.ServiceType
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import android.content.Context
import com.homelab.app.R
import com.homelab.app.util.localizedString
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject

@HiltViewModel
class PortainerViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val repository: PortainerRepository,
    private val settingsManager: SettingsManager,
    private val servicesRepository: ServicesRepository
) : ViewModel() {

    private val _endpoints = MutableStateFlow<List<PortainerEndpoint>>(emptyList())
    val endpoints: StateFlow<List<PortainerEndpoint>> = _endpoints

    private val _selectedEndpoint = MutableStateFlow<PortainerEndpoint?>(null)
    val selectedEndpoint: StateFlow<PortainerEndpoint?> = _selectedEndpoint

    private val _containers = MutableStateFlow<List<PortainerContainer>>(emptyList())
    val containers: StateFlow<List<PortainerContainer>> = _containers

    private val _isLoading = MutableStateFlow(true)
    val isLoading: StateFlow<Boolean> = _isLoading

    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error

    // --- Multiple Portainer instances ---

    val instances: StateFlow<List<ServiceConnection>> = settingsManager.portainerInstances
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val activeInstanceId: StateFlow<String?> = settingsManager.getConnection(ServiceType.PORTAINER)
        .map { it?.instanceId }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    private var fetchJob: Job? = null

    init {
        // When the active instance changes, drop everything loaded from the previous one
        viewModelScope.launch {
            settingsManager.getConnection(ServiceType.PORTAINER)
                .map { it?.instanceId }
                .distinctUntilChanged()
                .drop(1)
                .collect { instanceId ->
                    resetState()
                    if (instanceId != null) {
                        fetchAll()
                        launch { servicesRepository.checkReachability(ServiceType.PORTAINER) }
                    }
                }
        }
    }

    fun switchInstance(instanceId: String) {
        if (instanceId == activeInstanceId.value) return
        viewModelScope.launch {
            settingsManager.switchPortainerInstance(instanceId)
        }
    }

    fun removeInstance(instanceId: String) {
        viewModelScope.launch {
            settingsManager.removePortainerInstance(instanceId)
        }
    }

    private fun resetState() {
        fetchJob?.cancel()
        _endpoints.value = emptyList()
        _selectedEndpoint.value = null
        _containers.value = emptyList()
        _error.value = null
    }

    fun fetchAll() {
        fetchJob?.cancel()
        fetchJob = viewModelScope.launch {
            _isLoading.value = true
            _error.value = null
            try {
                val eps = repository.getEndpoints()
                _endpoints.value = eps
                val current = _selectedEndpoint.value
                // Keep the selection (refreshed) if it still exists, otherwise pick the first
                _selectedEndpoint.value = eps.firstOrNull { it.id == current?.id } ?: eps.firstOrNull()
                fetchContainers()
                _isLoading.value = false
            } catch (e: CancellationException) {
                // A newer fetch owns the loading state now
                throw e
            } catch (e: Exception) {
                _error.value = e.localizedMessage ?: context.localizedString(R.string.error_portainer_load)
                _isLoading.value = false
            }
        }
    }

    fun selectEndpoint(endpoint: PortainerEndpoint) {
        _selectedEndpoint.value = endpoint
        viewModelScope.launch {
            _error.value = null
            fetchContainers() 
        }
    }

    private suspend fun fetchContainers() {
        val ep = _selectedEndpoint.value ?: return
        try {
            val conts = repository.getContainers(ep.id)
            _containers.value = conts
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (_containers.value.isEmpty()) {
                _error.value = e.localizedMessage ?: context.localizedString(R.string.error_portainer_containers)
            }
        }
    }
}
