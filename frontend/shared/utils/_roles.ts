type RoleList = readonly (string | null | undefined)[]

/**
 * Read-only admin session of the beta service login (GOU-4879). It never counts as an editor role: a page or a route
 * opens itself to it with `hasAdminReadAccess`, next to `hasAdminAccess`.
 */
const ADMIN_READ_ROLE = 'role_admin_read'

const DEFAULT_EDIT_ROLES = ['ROLE_SITEEDITOR', 'XWIKIADMINGROUP']

const normalizeRoles = (roles: RoleList) =>
  roles
    .map(role => role?.trim().toLowerCase())
    .filter((role): role is string => Boolean(role))

const getNormalizedEditRoles = (allowedRoles?: RoleList | null) => {
  // Array check kept for malformed runtime config values (e.g. a plain string).
  const roles =
    Array.isArray(allowedRoles) && allowedRoles.length > 0
      ? allowedRoles
      : DEFAULT_EDIT_ROLES

  return normalizeRoles(roles)
}

/**
 * `allowedRoles` comes from the caller's runtime config (`public.editRoles`):
 * shared/ code cannot read the Nuxt or Nitro runtime config itself. A missing
 * or empty list falls back to the default editor roles.
 */
type AdminAccessOptions = {
  allowedRoles?: RoleList | null
}

export const hasAdminAccess = (
  roles?: RoleList | null,
  options?: AdminAccessOptions
) => {
  if (!roles || roles.length === 0) {
    return false
  }

  const allowedRoles = getNormalizedEditRoles(options?.allowedRoles)

  return roles.some(role => {
    if (!role) {
      return false
    }

    const normalized = role.trim().toLowerCase()
    return allowedRoles.includes(normalized)
  })
}

/** True for a session allowed to read the admin pages opened to it, and nothing else. */
export const hasAdminReadAccess = (roles?: RoleList | null): boolean =>
  normalizeRoles(roles ?? []).includes(ADMIN_READ_ROLE)
