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

/**
 * Helper Class for the IO package
 *
 * @author Tom Spirit
 */
final class AutostartTestHelper {

	/** Static class */
	private AutostartTestHelper() {
		// Static class
	}

	/**
	 * Restores a system property or clears it when its previous value was {@code null}.
	 *
	 * @param key           system property name
	 * @param previousValue original value or {@code null}
	 */
	static void restoreProperty( final String key, final String previousValue ) {
		if( previousValue == null )
			System.clearProperty( key );
		else
			System.setProperty( key, previousValue );
	}
}
