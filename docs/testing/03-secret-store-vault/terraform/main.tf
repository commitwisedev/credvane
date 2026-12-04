# Prepares a HashiCorp Vault (or OpenBao) for Credvane: its own KV v2 mount, a policy with exactly the permissions Credvane
# needs, an AppRole that carries the policy, and a limited token. Nothing here touches the mount Credvane itself uses.
terraform {
  required_version = ">= 1.6"
  required_providers {
    vault = {
      source  = "hashicorp/vault"
      version = "~> 4.0"
    }
  }
}

provider "vault" {
  address = var.address
  token   = var.admin_token
  # Use the token as is; do not try to create a child token (OpenBao and a root token both work either way).
  skip_child_token = true
}

resource "vault_mount" "kv" {
  path        = var.mount
  type        = "kv"
  options     = { version = "2" }
  description = "Credvane secret store test"
}

resource "vault_policy" "credvane" {
  name   = "credvane-test"
  policy = <<-EOT
    path "${var.mount}/data/${var.prefix}/*" {
      capabilities = ["create", "read", "update", "delete"]
    }
    path "${var.mount}/metadata/${var.prefix}/*" {
      capabilities = ["read", "delete"]
    }
  EOT
}

resource "vault_auth_backend" "approle" {
  type = "approle"
  path = var.approle_mount
}

resource "vault_approle_auth_backend_role" "credvane" {
  backend        = vault_auth_backend.approle.path
  role_name      = "credvane-test"
  token_policies = [vault_policy.credvane.name]
  token_ttl      = 3600
  token_max_ttl  = 14400
}

resource "vault_approle_auth_backend_role_secret_id" "credvane" {
  backend   = vault_auth_backend.approle.path
  role_name = vault_approle_auth_backend_role.credvane.role_name
}

# A token for the "token" sign-in method. Renewable, so Credvane's token does not die in an hour.
resource "vault_token" "credvane" {
  policies  = [vault_policy.credvane.name]
  no_parent = true
  ttl       = "24h"
  renewable = true
}
