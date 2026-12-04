output "settings" {
  description = "What to enter in Admin -> Settings -> Secret store -> Google Secret Manager."
  value = {
    project_id            = var.project_id
    service_account_email = google_service_account.credvane.email
  }
}

# The JSON key file's contents, to paste into "Service account key (JSON)". Also written by:
#   terraform output -raw service_account_key_json > key.json
output "service_account_key_json" {
  value     = base64decode(google_service_account_key.credvane.private_key)
  sensitive = true
}
