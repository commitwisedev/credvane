output "settings" {
  description = "What to enter in Admin -> Settings -> Secret store -> Azure Key Vault."
  value = {
    vault_url = azurerm_key_vault.credvane.vault_uri
    tenant_id = data.azurerm_client_config.current.tenant_id
    client_id = azuread_application.credvane.client_id
    vault     = azurerm_key_vault.credvane.name
  }
}

output "client_secret" {
  value     = azuread_application_password.credvane.value
  sensitive = true
}
