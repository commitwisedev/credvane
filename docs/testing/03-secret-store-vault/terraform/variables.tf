variable "address" {
  description = "Where Terraform reaches the server."
  type        = string
  default     = "http://localhost:8201"
}

variable "admin_token" {
  description = "A token that may create mounts, policies and auth methods (the root token of the dev server in docker-compose.yaml)."
  type        = string
  sensitive   = true
  default     = "root"
}

variable "mount" {
  description = "The KV v2 mount to create. Not the one Credvane's own store uses (secret)."
  type        = string
  default     = "credvane-test"
}

variable "prefix" {
  description = "The path under the mount where Credvane writes."
  type        = string
  default     = "credvane"
}

variable "approle_mount" {
  description = "Where the AppRole auth method is enabled."
  type        = string
  default     = "approle-test"
}
