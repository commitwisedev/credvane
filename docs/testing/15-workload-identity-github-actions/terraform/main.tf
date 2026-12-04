# A private GitHub repository with a manually started workflow that reads a credential from Credvane using the job's
# own OIDC token. The workflow needs no secret stored in GitHub: only the address of Credvane and the spec key, kept
# as repository variables.
terraform {
  required_version = ">= 1.6"
  required_providers {
    github = {
      source  = "integrations/github"
      version = "~> 6.0"
    }
  }
}

provider "github" {
  owner = var.owner
  token = var.github_token
}

resource "github_repository" "test" {
  name        = var.repository
  description = "Credvane workload identity test"
  visibility  = "private"
  auto_init   = true
}

resource "github_actions_variable" "credvane_url" {
  repository    = github_repository.test.name
  variable_name = "CREDVANE_URL"
  value         = var.credvane_url
}

resource "github_actions_variable" "spec_key" {
  repository    = github_repository.test.name
  variable_name = "SPEC_KEY"
  value         = var.spec_key
}

resource "github_repository_file" "workflow" {
  repository          = github_repository.test.name
  branch              = "main"
  file                = ".github/workflows/read-credential.yml"
  commit_message      = "Workflow that reads a credential from Credvane"
  overwrite_on_create = true
  content             = file("${path.module}/read-credential.yml")
}
