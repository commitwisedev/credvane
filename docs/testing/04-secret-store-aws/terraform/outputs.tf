output "settings" {
  description = "What to enter in Admin -> Settings -> Secret store -> AWS Secrets Manager."
  value = {
    region      = var.region
    name_prefix = var.prefix
    kms_key     = aws_kms_alias.credvane.name
    role_arn    = aws_iam_role.credvane.arn
    account_id  = data.aws_caller_identity.current.account_id
  }
}

output "access_key_id" {
  value = aws_iam_access_key.credvane.id
}

output "secret_access_key" {
  value     = aws_iam_access_key.credvane.secret
  sensitive = true
}
