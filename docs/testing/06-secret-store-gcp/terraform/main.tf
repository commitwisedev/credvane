# What Credvane needs in a Google Cloud project to keep values in Secret Manager: the API enabled, a service account
# with permission on secrets, and a key for it (the "service-account-key" sign-in).
terraform {
  required_version = ">= 1.6"
  required_providers {
    google = {
      source  = "hashicorp/google"
      version = "~> 6.0"
    }
  }
}

provider "google" {
  project = var.project_id
  region  = var.region
}

resource "google_project_service" "secretmanager" {
  service            = "secretmanager.googleapis.com"
  disable_on_destroy = false
}

resource "google_service_account" "credvane" {
  account_id   = var.name
  display_name = "Credvane secret store test"
  depends_on   = [google_project_service.secretmanager]
}

# The documented minimum: create and delete secrets, add versions, read versions. Secret Manager Admin is simpler and
# also works: set use_admin_role = true if the custom role is missing a permission Credvane turns out to need.
resource "google_project_iam_custom_role" "credvane" {
  count       = var.use_admin_role ? 0 : 1
  role_id     = replace("${var.name}_secrets", "-", "_")
  title       = "Credvane secrets (test)"
  description = "What Credvane needs to keep values in Secret Manager"
  permissions = [
    "secretmanager.secrets.create",
    "secretmanager.secrets.delete",
    "secretmanager.versions.add",
    "secretmanager.versions.access",
  ]
}

resource "google_project_iam_member" "credvane" {
  project = var.project_id
  role    = var.use_admin_role ? "roles/secretmanager.admin" : google_project_iam_custom_role.credvane[0].id
  member  = "serviceAccount:${google_service_account.credvane.email}"
}

resource "google_service_account_key" "credvane" {
  service_account_id = google_service_account.credvane.name
}
