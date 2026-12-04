variable "subscription_id" {
  description = "The subscription to create the vault in (az account show --query id -o tsv)."
  type        = string
}

variable "location" {
  description = "Azure region."
  type        = string
  default     = "westeurope"
}

variable "name" {
  description = "Base name for the resource group, vault (plus a random suffix) and app registration. At most 18 characters."
  type        = string
  default     = "credvane-test"
}

variable "allow_purge" {
  description = "Give the app the Purge permission. Set to false to test what Credvane does without it."
  type        = bool
  default     = true
}
