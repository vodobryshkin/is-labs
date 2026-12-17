package com.github.vodobryshkin.islab1.backend.service.imports;

import com.github.vodobryshkin.islab1.backend.domain.Color;
import com.github.vodobryshkin.islab1.backend.domain.Country;
import com.github.vodobryshkin.islab1.backend.domain.OrganizationType;
import com.github.vodobryshkin.islab1.backend.domain.Position;
import com.github.vodobryshkin.islab1.backend.domain.Status;
import com.github.vodobryshkin.islab1.backend.dto.address.AddressRequest;
import com.github.vodobryshkin.islab1.backend.dto.corrdinates.CoordinatesRequest;
import com.github.vodobryshkin.islab1.backend.dto.location.LocationRequest;
import com.github.vodobryshkin.islab1.backend.dto.organization.OrganizationRequest;
import com.github.vodobryshkin.islab1.backend.dto.person.PersonRequest;
import com.github.vodobryshkin.islab1.backend.dto.worker.WorkerRequest;
import jakarta.enterprise.context.ApplicationScoped;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.PushbackInputStream;
import java.io.Reader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.function.Function;
import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVParser;
import org.apache.commons.csv.CSVRecord;

/** Читает записи работников из CSV с именованными столбцами. */
@ApplicationScoped
public class CsvWorkerImportParser implements WorkerImportParser {
    private static final List<String> REQUIRED_COLUMNS = List.of(
            "name", "coordinates_x", "coordinates_y", "salary", "rating", "start_date");
    private static final byte[] UTF8_BOM = {(byte) 0xEF, (byte) 0xBB, (byte) 0xBF};

    @Override
    public String format() {
        return "csv";
    }

    @Override
    public List<WorkerRequest> parse(InputStream input) {
        try (Reader reader = reader(input);
                CSVParser parser = CSVFormat.DEFAULT.builder()
                        .setHeader()
                        .setSkipHeaderRecord(true)
                        .setTrim(true)
                        .build()
                        .parse(reader)) {
            if (!parser.getHeaderNames().containsAll(REQUIRED_COLUMNS)) {
                throw new ImportFailure(ImportFailure.Kind.FORMAT,
                        "The CSV header must include " + String.join(", ", REQUIRED_COLUMNS) + ".",
                        null);
            }
            List<WorkerRequest> records = new ArrayList<>();
            int row = 1;
            for (CSVRecord csvRecord : parser) {
                row++;
                try {
                    records.add(mapRecord(csvRecord));
                } catch (Exception e) {
                    throw new ImportFailure(ImportFailure.Kind.FORMAT,
                            "Failed to parse CSV row " + row + ".", row, List.of(), e);
                }
            }
            return records;
        } catch (IOException | UncheckedIOException | IllegalArgumentException e) {
            throw new ImportFailure(ImportFailure.Kind.FORMAT,
                    "The CSV file could not be read.", null, List.of(), e);
        }
    }

    private Reader reader(InputStream input) throws IOException {
        PushbackInputStream pushback = new PushbackInputStream(input, UTF8_BOM.length);
        byte[] prefix = pushback.readNBytes(UTF8_BOM.length);
        if (!Arrays.equals(prefix, UTF8_BOM)) {
            pushback.unread(prefix);
        }
        return new InputStreamReader(pushback, StandardCharsets.UTF_8);
    }

    private WorkerRequest mapRecord(CSVRecord record) {
        WorkerRequest worker = new WorkerRequest();
        worker.setName(get(record, "name"));

        CoordinatesRequest coordinates = new CoordinatesRequest();
        coordinates.setX(get(record, "coordinates_x", Integer::valueOf));
        coordinates.setY(get(record, "coordinates_y", Long::valueOf));
        worker.setCoordinates(coordinates);

        worker.setSalary(get(record, "salary", Double::valueOf));
        worker.setRating(get(record, "rating", Integer::valueOf));
        worker.setStartDate(get(record, "start_date", ZonedDateTime::parse));
        worker.setPosition(get(record, "position", Position::valueOf));
        worker.setStatus(get(record, "status", Status::valueOf));

        String hairColor = get(record, "person_hair_color");
        if (hairColor != null) {
            PersonRequest person = new PersonRequest();
            person.setEyeColor(get(record, "person_eye_color", Color::valueOf));
            person.setHairColor(Color.valueOf(hairColor));

            LocationRequest personLocation = new LocationRequest();
            personLocation.setX(get(record, "person_location_x", Integer::valueOf));
            personLocation.setY(get(record, "person_location_y", Integer::valueOf));
            personLocation.setZ(get(record, "person_location_z", Long::valueOf));
            person.setLocation(personLocation);

            person.setBirthday(get(record, "person_birthday", ZonedDateTime::parse));
            person.setWeight(get(record, "person_weight", Float::valueOf));
            person.setNationality(get(record, "person_nationality", Country::valueOf));
            worker.setPerson(person);
        }

        String orgName = get(record, "organization_full_name");
        if (orgName != null) {
            OrganizationRequest organization = new OrganizationRequest();
            organization.setFullName(orgName);
            organization.setAnnualTurnover(
                    get(record, "organization_annual_turnover", Float::valueOf));
            organization.setEmployeesCount(
                    get(record, "organization_employees_count", Long::valueOf));
            organization.setRating(get(record, "organization_rating", Integer::valueOf));
            organization.setType(get(record, "organization_type", OrganizationType::valueOf));

            AddressRequest official = new AddressRequest();
            official.setStreet(get(record, "organization_official_address_street"));
            Integer officialTownX = get(
                    record, "organization_official_address_town_x", Integer::valueOf);
            if (officialTownX != null) {
                LocationRequest town = new LocationRequest();
                town.setX(officialTownX);
                town.setY(get(record, "organization_official_address_town_y", Integer::valueOf));
                town.setZ(get(record, "organization_official_address_town_z", Long::valueOf));
                official.setTown(town);
            }
            organization.setOfficialAddress(official);

            AddressRequest postal = new AddressRequest();
            postal.setStreet(get(record, "organization_postal_address_street"));
            Integer postalTownX = get(
                    record, "organization_postal_address_town_x", Integer::valueOf);
            if (postalTownX != null) {
                LocationRequest town = new LocationRequest();
                town.setX(postalTownX);
                town.setY(get(record, "organization_postal_address_town_y", Integer::valueOf));
                town.setZ(get(record, "organization_postal_address_town_z", Long::valueOf));
                postal.setTown(town);
            }
            organization.setPostalAddress(postal);

            worker.setOrganization(organization);
        }

        return worker;
    }

    private String get(CSVRecord record, String column) {
        try {
            String value = record.get(column);
            return value != null && !value.isEmpty() ? value : null;
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private <T> T get(CSVRecord record, String column, Function<String, T> convert) {
        String value = get(record, column);
        return value == null ? null : convert.apply(value);
    }
}
