package org.open4goods.commons.services;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.open4goods.services.serialisation.service.SerialisationService;

/**
 * Loading of the datasource YAML files by {@link DataSourceConfigService}.
 */
class DataSourceConfigServiceTest {

    @TempDir
    Path folder;

    @Test
    void aFeedKeyIsKnownFromTheFirstCall() throws IOException {
        write("shop.yml", "name: shop.example\nfeedKey: Shop FR\n");

        assertThat(service(folder).getDatasourcePropertiesForFeed("Shop FR").getName()).isEqualTo("shop.example");
    }

    @Test
    void aDatasourceIsFoundByItsFileName() throws IOException {
        write("shop.yml", "name: shop.example\n");

        DataSourceConfigService service = service(folder);

        assertThat(service.getDatasourceConfig("shop.yml").getName()).isEqualTo("shop.example");
        assertThat(service.getDatasourceConfig("shop.yml").getDatasourceConfigName()).isEqualTo("shop.yml");
        assertThat(service.getDatasourceConfig("other.yml")).isNull();
        assertThat(service.getDatasourceConfig(null)).isNull();
    }

    @Test
    void aDatasourceWithoutFeedKeyAnswersNoFeed() throws IOException {
        write("shop.yml", "name: shop.example\n");

        DataSourceConfigService service = service(folder);

        assertThat(service.getDatasourcePropertiesForFeed(null)).isNull();
        assertThat(service.getDatasourcePropertiesForFeed("")).isNull();
    }

    @Test
    void anUnreadableFileLeavesTheOthers() throws IOException {
        write("broken.yml", "name: [unclosed\n");
        write("shop.yml", "name: shop.example\n");

        assertThat(service(folder).datasourceConfigs()).containsOnlyKeys("shop.yml");
    }

    @Test
    void aMissingFolderGivesNoDatasource() {
        assertThat(service(folder.resolve("missing")).datasourceConfigs()).isEmpty();
    }

    private void write(String fileName, String yaml) throws IOException {
        Files.writeString(folder.resolve(fileName), yaml);
    }

    private static DataSourceConfigService service(Path folder) {
        return new DataSourceConfigService(folder.toString(), new SerialisationService());
    }
}
