/*
 * vertigo - application development platform
 *
 * Copyright (C) 2013-2026, Vertigo.io, team@vertigo.io
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package io.vertigo.studio.plugins.generator.vertigo.task.test;

import java.sql.SQLException;

import io.vertigo.core.lang.VUserException;
import io.vertigo.core.lang.WrappedException;
import io.vertigo.datamodel.smarttype.definitions.ConstraintException;

/**
 * Vérifieur d'objets d'accès aux données.
 * @author sezratty
 *
 */
public class TaskTestDaoChecker {

	/**
	 * Appelle une action de DAO.
	 * On ne vérifie que la sémantique : SQL valide et modèle valide.
	 * Les erreurs liées aux données ne font pas tomber le test en erreur.
	 * @param action Action appelant le DAO à tester.
	 */
	public void semantics(final Runnable action) {
		try {
			action.run();
		} catch (final VUserException vue) {
			// Erreur utilisateur liées aux données
			// On considère que le test est OK.
		} catch (final WrappedException e) {
			if (isDataCase(e)) {
				// Contrainte sur les données (ex : la requête ne retourne aucune ligne alors que le résultat est obligatoire)
				// ou erreur de données de la base (ex : conversion invalide ou contrainte check d'une valeur factice) : on considère que le test est OK.
				return;
			}
			throw e;
		}
		// Autre erreur : elle fait tomber le test en erreur.
	}

	/**
	 * @return if the cause is an error of the data : a ConstraintException (the validation of the data : task params or result, see TaskResult),
	 * or a SQLException of the SQL state class 22 or 23 (data exception or integrity constraint violation of the SQL standard : invalid conversion,
	 * value out of range, check or not null constraint...)
	 */
	private static boolean isDataCase(final WrappedException e) {
		for (Throwable cause = e.getCause(); cause != null; cause = cause.getCause()) {
			if (cause instanceof ConstraintException
					|| (cause instanceof final SQLException sqlException && isDataSqlState(sqlException.getSQLState()))) {
				return true;
			}
		}
		return false;
	}

	private static boolean isDataSqlState(final String sqlState) {
		return sqlState != null && (sqlState.startsWith("22") || sqlState.startsWith("23"));
	}
}
