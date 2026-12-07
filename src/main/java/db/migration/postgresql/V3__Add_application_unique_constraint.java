package db.migration.postgresql;

import com.company.jobportal.config.ApplicationUniqueConstraintMigrationHelper;
import org.flywaydb.core.api.migration.BaseJavaMigration;
import org.flywaydb.core.api.migration.Context;

public class V3__Add_application_unique_constraint extends BaseJavaMigration {

    @Override
    public void migrate(Context context) throws Exception {
        ApplicationUniqueConstraintMigrationHelper.execute(context);
    }
}
