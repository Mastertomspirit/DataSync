package de.spiritscorp.datasync.boot;

/*-
 * 		Data Sync
 *
 * 		Copyright ©   2022    The Spirit
 * 		@email                        thespirit@spiritscorp.network
 *
 * 		This program is free software; you can redistribute it and/or modify
 * 		it under the terms of the GNU General Public License as published by
 * 		the Free Software Foundation; either version 3 of the License, or
 * 		(at your option) any later version.
 *
 * 		This program is distributed in the hope that it will be useful,
 * 		but WITHOUT ANY WARRANTY; without even the implied warranty of
 * 		MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.
 * 		See the GNU General Public License for more details.
 *
 * 		You should have received a copy of the GNU General Public License
 * 		along with this program. If not, see <http://www.gnu.org/licenses/>.
 */

import java.io.IOException;
import java.net.URISyntaxException;

import de.spiritscorp.datasync.io.Debug;

/**
 * Manages per-user Windows autostart entries for DataSync under the current user's Registry Run key.
 * Delegates shared flag and path resolution to {@link AutostartManager}.
 *
 * @author Tom Spirit
 */
final class WindowsAutostart {

	/** Parent manager providing shared JVM arguments and boot flag resolution. */
	private final AutostartManager manager;

	/** Current-user Windows registry key holding programs launched on sign-in. */
	static final String REG_RUN_KEY = "HKEY_CURRENT_USER\\SOFTWARE\\Microsoft\\Windows\\CurrentVersion\\Run";

	/**
	 * Creates a new {@code WindowsAutostart} handler backed by the given {@link AutostartManager}.
	 *
	 * @param manager parent manager supplying shared autostart configuration
	 */
	WindowsAutostart( final AutostartManager manager ) {
		this.manager = manager;
	}

	/**
	 * Adds or deletes the {@code DataSync} value under {@link #REG_RUN_KEY} via {@code reg.exe}. Uses {@link AutostartManager#JPKG_PATH_PROP}
	 * when launched from a {@code jpackage} image, otherwise builds a {@code javaw.exe} command using {@link AutostartManager#JAVA_ARGS}.
	 *
	 * @param set {@code true} to register or overwrite the Run entry, {@code false} to delete it
	 * @return {@code true} unless launching {@code reg.exe} fails
	 */
	boolean configureWindowsAutostart( final boolean set ) {
		final String regCmd = "reg";
		try {
			if( set ) {
				final String dataPayload;
				final String exePath = System.getProperty( AutostartManager.JPKG_PATH_PROP );
				final String flags = String.join( " ", manager.computeBootFlags() );
				if( exePath == null || exePath.isBlank() ) {
					final String javaPath = System.getProperty( "sun.boot.library.path" );
					final String file = manager.resolveJarPath().toString();
					dataPayload = String.format( "%s\\javaw.exe %s %s %s", javaPath, AutostartManager.JAVA_ARGS, file, flags );
				}else {
					dataPayload = String.format( "%s %s", exePath, flags );
				}

				Debug.printDebug( "[WindowsAutostart] Registering Windows autostart: %s", dataPayload );
				final ProcessBuilder pBuilder = new ProcessBuilder( regCmd, "add", REG_RUN_KEY, "/v", "DataSync", "/t", "REG_SZ", "/d", dataPayload, "/f" );
				pBuilder.start();
			}else {
				Debug.printDebug( "[WindowsAutostart] Removing Windows autostart entry" );
				final ProcessBuilder pBuilder = new ProcessBuilder( regCmd, "delete", REG_RUN_KEY, "/v", "DataSync", "/f" );
				pBuilder.start();
			}
		}catch( final IOException | IllegalStateException | URISyntaxException e ) {
			Debug.printError( "[WindowsAutostart Error] Set Windows registry autostart tracking hive failed: %s", e.getMessage() );
			Debug.printException( getClass(), e );
			return false;
		}
		return true;
	}
}
