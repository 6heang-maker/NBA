package com.nbagm.entity;

import jakarta.persistence.*;
import java.util.Set;

@Entity
@Table(uniqueConstraints = @UniqueConstraint(columnNames = {"save_id", "source_player_id"}))
public class GamePlayer {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @ManyToOne(optional = false, fetch = FetchType.LAZY)
    @JoinColumn(name = "save_id")
    private SaveGame save;
    @ManyToOne(optional = false, fetch = FetchType.LAZY)
    @JoinColumn(name = "source_player_id")
    private Player source;
    private String teamCode;
    private int age;
    @Embedded
    private Ratings ratings;
    private long salary;
    private int contractEndYear;
    private boolean starter;
    private int rotationMinutes;
    private Boolean retired;
    private String draftRightsTeam;
    @Embedded
    private Extension extension;

    protected GamePlayer() {}

    public GamePlayer(SaveGame save, Player source, long salary) {
        this.save = save;
        this.source = source;
        var data = source.data();
        teamCode = data.teamCode();
        age = data.age();
        ratings = data.ratings();
        this.salary = salary;
        contractEndYear = data.contractEndYear();
    }

    public record View(Long id, String sourcePlayerId, String name, String position, int age,
                       Ratings ratings, String teamCode, long salary, int contractEndYear,
                       boolean starter, int rotationMinutes, long originalSalary, Extension extension,
                       String openingSalaryBasis, String openingEndBasis) {}

    @Embeddable
    public record Extension(@Column(name = "extension_salary") long annualSalary,
                            @Column(name = "extension_start_year") int startYear,
                            @Column(name = "extension_end_year") int endYear) {}

    public View view() {
        var data = source.data();
        var historical = data.historical();
        String salaryBasis = historical == null ? null : historical.salaryBasis();
        long originalSalary = "GAME_ESTIMATE".equals(salaryBasis) ? 0 : data.salary();
        return new View(id, data.id(), data.name(), data.position(), age, ratings, teamCode,
                salary, contractEndYear, starter, rotationMinutes, originalSalary, extension,
                salaryBasis, historical == null ? null : historical.contractEndBasis());
    }

    public void setRotation(boolean starter, int rotationMinutes) {
        this.starter = starter;
        this.rotationMinutes = rotationMinutes;
    }

    public static Set<String> positionRoles(String position) {
        return switch (position) {
            case "G" -> Set.of("PG", "SG");
            case "F" -> Set.of("SF", "PF");
            case "GF", "FG" -> Set.of("SG", "SF");
            case "FC", "CF" -> Set.of("PF", "C");
            default -> Set.of(position);
        };
    }

    public void transferTo(String newTeam) {
        teamCode = newTeam;
        setRotation(false, 0);
    }

    public void changeContract(long annualSalary, int endYear) {
        salary = annualSalary;
        contractEndYear = endYear;
    }

    public void release() {
        transferTo(null);
        changeContract(0, 0);
        extension = null;
    }

    public void signWith(String team, long annualSalary, int endYear) {
        transferTo(team);
        changeContract(annualSalary, endYear);
        draftRightsTeam = null;
    }

    public void develop(Ratings nextRatings) {
        age++;
        ratings = nextRatings;
    }

    public void retire() {
        retired = true;
        draftRightsTeam = null;
        release();
    }

    public void reserveExtension(long annualSalary, int startYear, int endYear) {
        extension = new Extension(annualSalary, startYear, endYear);
    }

    public boolean applyExtension(int year) {
        if (extension == null || extension.startYear() != year) return false;
        changeContract(extension.annualSalary(), extension.endYear());
        extension = null;
        return true;
    }

    public long salaryInSeason(int year) {
        if (extension != null && year >= extension.startYear()) {
            return year <= extension.endYear() ? extension.annualSalary() : 0;
        }
        return year <= contractEndYear ? salary : 0;
    }

    public void setDraftRights(String team) { draftRightsTeam = team; }

    public Long getId() { return id; }
    public String getTeamCode() { return teamCode; }
    public String getName() { return source.data().name(); }
    public String getPosition() { return source.data().position(); }
    public Ratings getRatings() { return ratings; }
    public int getAge() { return age; }
    public long getSalary() { return salary; }
    public int getContractEndYear() { return contractEndYear; }
    public Extension getExtension() { return extension; }
    public String getDraftRightsTeam() { return draftRightsTeam; }
    public String getSourceId() { return source.data().id(); }
    public int getEntryYear() { return source.data().entryYear(); }
    public String getEntryType() { return source.data().entryType(); }
    public boolean isRetired() { return Boolean.TRUE.equals(retired); }
    public boolean isFreeAgent() { return teamCode == null && draftRightsTeam == null && !isRetired(); }
    public int remainingYears(int seasonEndYear) { return Math.max(0, contractEndYear - seasonEndYear + 1); }
    public boolean isStarter() { return starter; }
    public int getRotationMinutes() { return rotationMinutes; }
}
