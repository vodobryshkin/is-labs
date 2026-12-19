package com.github.vodobryshkin.islab1.backend.service;

import com.github.vodobryshkin.islab1.backend.domain.Coordinates;
import com.github.vodobryshkin.islab1.backend.domain.Location;
import com.github.vodobryshkin.islab1.backend.domain.Organization;
import com.github.vodobryshkin.islab1.backend.domain.Person;
import com.github.vodobryshkin.islab1.backend.domain.Status;
import com.github.vodobryshkin.islab1.backend.domain.Worker;
import com.github.vodobryshkin.islab1.backend.dto.common.ListQuery;
import com.github.vodobryshkin.islab1.backend.events.EventSessions;
import com.github.vodobryshkin.islab1.backend.repository.CoordinatesRepository;
import com.github.vodobryshkin.islab1.backend.repository.LocationRepository;
import com.github.vodobryshkin.islab1.backend.repository.PersonRepository;
import com.github.vodobryshkin.islab1.backend.repository.UserRepository;
import com.github.vodobryshkin.islab1.backend.repository.WorkerRepository;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.transaction.Transactional;
import java.util.List;
import java.util.Optional;

/**
 * Операции с работниками.
 * Бизнес-отказы прерывают транзакцию исключением, в том числе при вызове из составной операции.
 */
@ApplicationScoped
public class WorkerService {
    private static final String WORKER = "worker";

    private final WorkerRepository repository;
    private final UserRepository userRepository;
    private final CoordinatesRepository coordinatesRepository;
    private final PersonRepository personRepository;
    private final LocationRepository locationRepository;
    private final OrganizationService organizationService;
    private final EventSessions events;
    private final DomainRules rules;

    /**
     * Создаёт сервис.
     *
     * @param repository хранилище работников
     * @param userRepository хранилище пользователей
     * @param coordinatesRepository хранилище координат
     * @param personRepository хранилище персон
     * @param locationRepository хранилище локаций
     * @param organizationService поиск, проверка и создание организации
     * @param events уведомление об изменениях после фиксации транзакции
     * @param rules новые доменные правила и блокировка записи
     */
    @Inject
    public WorkerService(WorkerRepository repository, UserRepository userRepository,
            CoordinatesRepository coordinatesRepository, PersonRepository personRepository,
            LocationRepository locationRepository, OrganizationService organizationService,
            EventSessions events, DomainRules rules) {
        this.repository = repository;
        this.userRepository = userRepository;
        this.coordinatesRepository = coordinatesRepository;
        this.personRepository = personRepository;
        this.locationRepository = locationRepository;
        this.organizationService = organizationService;
        this.events = events;
        this.rules = rules;
    }

    /**
     * Нужен CDI для создания клиентского прокси, прикладной код его не вызывает.
     */
    protected WorkerService() {
        this(null, null, null, null, null, null, null, null);
    }

    /**
     * Создаёт работника вместе с новыми вложенными объектами в одной транзакции.
     * Создатель -- вошедший пользователь, дату создания задаёт сервер.
     *
     * @param worker работник, у ссылок на координаты, персону и организацию задан только ID
     * @param username логин вошедшего пользователя
     * @return DONE с ID созданного работника
     * @throws WorkerOperationException при отсутствии ссылки или конфликте
     */
    @Transactional
    public Change create(Worker worker, String username) {
        rules.beginWrite();
        Optional<Change> refusal = refusal(worker, null);

        if (refusal.isPresent()) {
            throw new WorkerOperationException(refusal.get());
        }

        worker.setUser(userRepository.findByUsername(username).orElseThrow());
        worker.setCoordinates(persistOrFind(worker.getCoordinates()));
        worker.setOrganization(persistOrFind(worker.getOrganization()));
        Person person = worker.getPerson();
        worker.setPerson(null);
        repository.save(worker);
        attach(worker, person);
        events.changed();

        return new Change(Outcome.DONE, worker.getId().longValue(), null, null);
    }

    /**
     * Заменяет поля и привязки работника, создатель и дата создания не меняются.
     * Прежняя персона отвязывается, но не удаляется.
     *
     * @param id ID работника
     * @param values новые значения, организация -- только ссылка или null
     * @return DONE с ID обновлённого работника
     * @throws WorkerOperationException при отсутствии работника, ссылки или конфликте
     */
    @Transactional
    public Change update(int id, Worker values) {
        rules.beginWrite();
        Optional<Worker> found = repository.findCurrentById(id);

        if (found.isEmpty()) {
            throw new WorkerOperationException(
                    new Change(Outcome.NOT_FOUND, null, WORKER, (long) id));
        }

        Optional<Change> refusal = refusal(values, id);

        if (refusal.isPresent()) {
            throw new WorkerOperationException(refusal.get());
        }

        Worker target = found.get();
        target.setName(values.getName());
        target.setCoordinates(persistOrFind(values.getCoordinates()));
        target.setOrganization(persistOrFind(values.getOrganization()));
        target.setSalary(values.getSalary());
        target.setRating(values.getRating());
        target.setStartDate(values.getStartDate());
        target.setPosition(values.getPosition());
        target.setStatus(values.getStatus());
        Person current = target.getPerson();
        Person next = values.getPerson();

        if (current != null && (next == null || !current.getId().equals(next.getId()))) {
            personRepository.unlink(current);
            target.setPerson(null);
        }

        attach(target, next);
        events.changed();

        return new Change(Outcome.DONE, (long) id, null, null);
    }

    /**
     * Удаляет работника, если с ним не связана персона.
     *
     * @param id ID работника
     * @return DONE
     * @throws WorkerOperationException при отсутствии работника или связанной персоне
     */
    @Transactional
    public Outcome delete(int id) {
        rules.beginWrite();
        Optional<Worker> worker = repository.findCurrentById(id);

        if (worker.isEmpty()) {
            throw new WorkerOperationException(
                    new Change(Outcome.NOT_FOUND, null, WORKER, (long) id));
        }

        if (repository.isReferencedByPerson(id)) {
            throw new WorkerOperationException(
                    new Change(Outcome.IN_USE, null, WORKER, (long) id));
        }

        repository.delete(worker.get());
        events.changed();

        return Outcome.DONE;
    }

    /**
     * Назначает работнику существующую организацию и статус HIRED.
     *
     * @param workerId ID работника
     * @param organizationId ID существующей организации
     * @return DONE
     * @throws WorkerOperationException при отсутствии работника или организации
     */
    @Transactional
    public Outcome hire(int workerId, long organizationId) {
        rules.beginWrite();
        Optional<Worker> worker = repository.findCurrentById(workerId);

        if (worker.isEmpty()) {
            throw new WorkerOperationException(
                    new Change(Outcome.NOT_FOUND, null, WORKER, (long) workerId));
        }

        Organization organization = organizationService.find(organizationId).orElse(null);

        if (organization == null) {
            throw new WorkerOperationException(
                    new Change(Outcome.REFERENCE_NOT_FOUND, null, "organization", organizationId));
        }

        Worker target = worker.get();
        if (rules.directorTaken(organization, target.getPosition(), Status.HIRED, workerId)) {
            throw new WorkerOperationException(
                    new Change(Outcome.CONFLICT, null, "director", organization.getId()));
        }

        if (target.getStatus() != Status.HIRED || target.getOrganization() == null
                || !target.getOrganization().getId().equals(organizationId)) {
            target.setOrganization(organization);
            target.setStatus(Status.HIRED);
            events.changed();
        }

        return Outcome.DONE;
    }

    /**
     * Считает работников с указанным статусом.
     *
     * @param status статус, null -- работники без статуса
     * @return количество
     */
    public long countByStatus(Status status) {
        return repository.countByStatus(status);
    }

    /**
     * Считает работников со статусом выше заданного в порядке
     * HIRED < RECOMMENDED_FOR_PROMOTION < REGULAR, без статуса не учитываются.
     *
     * @param status статус для сравнения
     * @return количество
     */
    public long countByStatusGreaterThan(Status status) {
        return switch (status) {
            case HIRED -> repository.countByStatusIn(
                    List.of(Status.RECOMMENDED_FOR_PROMOTION, Status.REGULAR));
            case RECOMMENDED_FOR_PROMOTION -> repository.countByStatusIn(List.of(Status.REGULAR));
            case REGULAR -> 0;
        };
    }

    /**
     * Возвращает всех работников с рейтингом строго меньше порога.
     *
     * @param rating порог
     * @return работники по возрастанию ID
     */
    public List<Worker> findByRatingLessThan(int rating) {
        return repository.findByRatingLessThan(rating);
    }

    /**
     * Ищет работника.
     *
     * @param id ID работника
     * @return работник с вложенными объектами или пустой результат
     */
    public Optional<Worker> find(int id) {
        return repository.findById(id);
    }

    /**
     * Возвращает страницу работников с фильтрами по подстроке.
     *
     * @param query параметры страницы
     * @param name подстрока имени или null
     * @param position подстрока должности или null
     * @param status подстрока статуса или null
     * @return работники страницы
     */
    public List<Worker> findPage(ListQuery query, String name, String position, String status) {
        return repository.findPage(query, name, position, status);
    }

    /**
     * Считает работников с фильтрами по подстроке.
     *
     * @param name подстрока имени или null
     * @param position подстрока должности или null
     * @param status подстрока статуса или null
     * @return количество
     */
    public long count(String name, String position, String status) {
        return repository.count(name, position, status);
    }

    /**
     * Первая причина отказа: ненайденная ссылка или конфликт, без записи в БД.
     * owner -- ID обновляемого работника, его собственная персона не конфликтует.
     */
    private Optional<Change> refusal(Worker worker, Integer owner) {
        Long coordinatesId = worker.getCoordinates().getId();

        if (coordinatesId != null && coordinatesRepository.findById(coordinatesId).isEmpty()) {
            return Optional.of(
                    new Change(Outcome.REFERENCE_NOT_FOUND, null, "coordinates", coordinatesId));
        }

        Organization organization = worker.getOrganization();
        Optional<Change> refusal = organizationRefusal(organization);

        if (refusal.isPresent()) {
            return refusal;
        }
        if (rules.directorTaken(organization, worker.getPosition(), worker.getStatus(), owner)) {
            return Optional.of(
                    new Change(Outcome.CONFLICT, null, "director", organization.getId()));
        }
        return personRefusal(worker.getPerson(), owner);
    }

    private Optional<Change> organizationRefusal(Organization organization) {
        if (organization == null) {
            return Optional.empty();
        }

        if (organization.getId() == null) {
            return organizationService.refusal(organization);
        }

        long id = organization.getId();
        return organizationService.find(id).isPresent()
                ? Optional.empty()
                : Optional.of(new Change(Outcome.REFERENCE_NOT_FOUND, null, "organization", id));
    }

    /**
     * Существующая персона блокируется до конца транзакции: одновременные запросы
     * не привяжут её к двум работникам.
     */
    private Optional<Change> personRefusal(Person person, Integer owner) {
        if (person == null) {
            return Optional.empty();
        }

        Long personId = person.getId();
        if (personId == null) {
            Long locationId = person.getLocation().getId();
            return locationId != null && locationRepository.findById(locationId).isEmpty()
                    ? Optional.of(new Change(
                            Outcome.REFERENCE_NOT_FOUND, null, "location", locationId))
                    : Optional.empty();
        }

        Person existing = personRepository.findByIdForUpdate(personId).orElse(null);

        if (existing == null) {
            return Optional.of(new Change(Outcome.REFERENCE_NOT_FOUND, null, "person", personId));
        }

        Worker holder = existing.getWorker();

        return holder == null || holder.getId().equals(owner)
                ? Optional.empty()
                : Optional.of(new Change(Outcome.CONFLICT, null, "person", personId));
    }

    /**
     * Ссылки уже проверены refusal в этой транзакции.
     */
    private Coordinates persistOrFind(Coordinates coordinates) {
        if (coordinates.getId() != null) {
            return coordinatesRepository.findById(coordinates.getId()).orElseThrow();
        }

        coordinatesRepository.save(coordinates);

        return coordinates;
    }

    private Organization persistOrFind(Organization organization) {
        if (organization == null || organization.getId() != null) {
            return organization == null
                    ? null
                    : organizationService.find(organization.getId()).orElseThrow();
        }

        Change change = organizationService.create(organization);

        if (change.getOutcome() != Outcome.DONE) {
            throw new WorkerOperationException(change);
        }

        return organization;
    }

    /**
     * Привязка задаётся со стороны персоны: внешний ключ -- persons.worker_id.
     */
    private void attach(Worker worker, Person person) {
        if (person == null) {
            return;
        }

        Person target = person.getId() == null
                ? person
                : personRepository.findById(person.getId()).orElseThrow();

        if (target.getId() == null) {
            Location location = target.getLocation();
            target.setLocation(location.getId() == null
                    ? location
                    : locationRepository.findById(location.getId()).orElseThrow());
            if (location.getId() == null) {
                locationRepository.save(location);
            }
            target.setWorker(worker);
            personRepository.save(target);
        } else {
            target.setWorker(worker);
        }

        worker.setPerson(target);
    }
}
