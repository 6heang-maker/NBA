package com.nbagm.entity;

import jakarta.persistence.Entity;
import jakarta.persistence.Id;

@Entity
public class CatalogVersion {
    @Id
    private String id;

    private String digest;
    @jakarta.persistence.Column(length = 2048)
    private String source;
    @jakarta.persistence.Column(length = 2048)
    private String reuseBasis;
    @jakarta.persistence.Column(length = 2048)
    private String ratingsBasis;
    private String entryYearBasis;
    private String dataKind;

    protected CatalogVersion() {}

    public CatalogVersion(String id, String digest, String source, String reuseBasis,
                          String ratingsBasis, String entryYearBasis, String dataKind) {
        this.id = id;
        this.digest = digest;
        this.source = source;
        this.reuseBasis = reuseBasis;
        this.ratingsBasis = ratingsBasis;
        this.entryYearBasis = entryYearBasis;
        this.dataKind = dataKind;
    }

    public String getDigest() { return digest; }
    public String getSource() { return source; }
    public String getDataKind() {
        if (dataKind != null) return dataKind;
        return source != null && source.startsWith("Fictional development fixture") ? "FICTIONAL" : "UNSPECIFIED";
    }
}
