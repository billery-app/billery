package de.billery.export;

import java.util.List;

/** Tenant-scoped facts supplied only by the hosted deployment. */
public interface ProcedureTeam {
  /** One verified email and role per member of the active company. */
  List<String> members();

  /** Upload medium without bucket names or connection details. */
  boolean objectStorage();
}
