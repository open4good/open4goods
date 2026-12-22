package org.open4goods.model;

/**
 * Constants for roles
 */
public class RolesConstants {

	public static final String ROLE_CRAWLER = "ROLE_CRAWLER";
	public static final String ROLE_USER = "ROLE_USER";
	public static final String ROLE_ADMIN = "XWIKIADMINGROUP";
	public static final String ROLE_TESTER = "ROLE_TESTER";
	public static final String ACTUATOR_ADMIN_ROLE = "XWIKIADMINGROUP";
	//public static final String ROLE_XWIKI_ALL = "ROLE_XWIKIALLGROUP";
	public static final String ROLE_XWIKI_ALL = "XWIKIALLGROUP";
	public static final String ROLE_ANONYMOUS = "ROLE_ANONYMOUS";
	public static final String ROLE_FRONTEND = "ROLE_FRONTEND";
	public static final String ROLE_EDITOR = "ROLE_SITEEDITOR";
	/** The dedicated Metriks key of api: {@code /api/metriks/**} only, nothing else (GOU-1412). */
	public static final String ROLE_METRIKS = "ROLE_METRIKS";
	/**
	 * Read-only admin session of the beta service login (GOU-4879): the Nuxt server accepts it on the admin pages opened
	 * to it, in {@code GET} and {@code HEAD}. It opens nothing in front-api and is never given with an editor role.
	 */
	public static final String ROLE_ADMIN_READ = "ROLE_ADMIN_READ";




}
