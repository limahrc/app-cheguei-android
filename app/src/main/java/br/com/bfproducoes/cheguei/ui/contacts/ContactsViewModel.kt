package br.com.bfproducoes.cheguei.ui.contacts

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import br.com.bfproducoes.cheguei.data.repository.ContactsRepository
import br.com.bfproducoes.cheguei.domain.model.Contact
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class ContactsUiState(
    val emailInput: String = "",
    val isSubmitting: Boolean = false,
    val statusMessage: String? = null,
    val isError: Boolean = false
)

class ContactsViewModel(
    private val contactsRepository: ContactsRepository,
    private val ownerUid: String,
    private val ownerEmail: String
) : ViewModel() {

    val contacts: StateFlow<List<Contact>> = contactsRepository.observeContacts(ownerUid)
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = emptyList()
        )

    private val _uiState = MutableStateFlow(ContactsUiState())
    val uiState: StateFlow<ContactsUiState> = _uiState.asStateFlow()

    fun onEmailInputChange(value: String) {
        _uiState.update { it.copy(emailInput = value, statusMessage = null, isError = false) }
    }

    fun addContact() {
        val current = _uiState.value
        if (current.isSubmitting) return

        viewModelScope.launch {
            _uiState.update { it.copy(isSubmitting = true, statusMessage = null, isError = false) }

            val result = contactsRepository.addContactByEmail(
                ownerUid = ownerUid,
                ownerEmail = ownerEmail,
                targetEmail = current.emailInput
            )

            result.fold(
                onSuccess = { added ->
                    _uiState.update {
                        it.copy(
                            emailInput = "",
                            isSubmitting = false,
                            statusMessage = "${added.displayName} foi adicionado aos seus contatos.",
                            isError = false
                        )
                    }
                },
                onFailure = { err ->
                    _uiState.update {
                        it.copy(
                            isSubmitting = false,
                            statusMessage = err.localizedMessage ?: "Erro ao buscar contato.",
                            isError = true
                        )
                    }
                }
            )
        }
    }

    fun removeContact(contact: Contact) {
        viewModelScope.launch {
            contactsRepository.removeContact(ownerUid, contact.uid).fold(
                onSuccess = {
                    _uiState.update {
                        it.copy(
                            statusMessage = "${contact.displayName} removido da lista.",
                            isError = false
                        )
                    }
                },
                onFailure = { err ->
                    _uiState.update {
                        it.copy(
                            statusMessage = err.localizedMessage ?: "Erro ao remover contato.",
                            isError = true
                        )
                    }
                }
            )
        }
    }

    class Factory(
        private val contactsRepository: ContactsRepository,
        private val ownerUid: String,
        private val ownerEmail: String
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return ContactsViewModel(contactsRepository, ownerUid, ownerEmail) as T
        }
    }
}
